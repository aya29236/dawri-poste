package tn.dawri.poste.data.repository;

import android.content.Context;
import android.util.Log;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;

import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.SetOptions;
import com.google.gson.Gson;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import tn.dawri.poste.core.ExecutorProvider;
import tn.dawri.poste.data.local.dao.PendingActionDao;
import tn.dawri.poste.data.local.dao.UserDao;
import tn.dawri.poste.data.local.entity.NotificationEntity;
import tn.dawri.poste.data.local.entity.PendingActionEntity;
import tn.dawri.poste.data.local.entity.UserEntity;
import tn.dawri.poste.domain.model.PendingActionType;
import tn.dawri.poste.work.SyncScheduler;

/**
 * Manages owner profile (with Base64 thumbnail <= 25 KB), safe preferences,
 * notifications history (.limit(50)), and WorkManager-coalesced offline sync.
 */
public class UserRepository {
    private final Context appContext;
    private final UserDao userDao;
    private final PendingActionDao pendingActionDao;
    @Nullable
    private final FirebaseFirestore firestore;
    private final Gson gson;
    private final ExecutorProvider executors;

    public UserRepository(Context appContext, UserDao userDao, PendingActionDao pendingActionDao,
                          @Nullable FirebaseFirestore firestore, Gson gson, ExecutorProvider executors) {
        this.appContext = appContext.getApplicationContext();
        this.userDao = userDao;
        this.pendingActionDao = pendingActionDao;
        this.firestore = firestore;
        this.gson = gson;
        this.executors = executors;
    }

    public LiveData<UserEntity> observeUser(String uid) {
        return userDao.observeUser(uid);
    }

    public LiveData<List<NotificationEntity>> observeNotifications(String uid) {
        return userDao.observeNotifications(uid);
    }

    public LiveData<Integer> observePendingSyncCount() {
        return pendingActionDao.observePendingCount();
    }

    @Nullable
    public ListenerRegistration syncUserProfile(String uid) {
        if (firestore == null || uid == null) return null;
        return firestore.collection("users").document(uid)
                .addSnapshotListener((snap, err) -> {
                    if (err != null || snap == null || !snap.exists()) return;
                    String displayName = snap.getString("displayName");
                    String email = snap.getString("email");
                    String phone = snap.getString("phone");
                    String photo = snap.getString("photoBase64");
                    Object prefs = snap.get("preferences");
                    String prefsJson = prefs != null ? gson.toJson(prefs) : "{}";
                    executors.db().execute(() -> userDao.upsertUser(new UserEntity(
                            uid,
                            displayName != null ? displayName : "",
                            email != null ? email : "",
                            phone != null ? phone : "",
                            photo,
                            prefsJson,
                            System.currentTimeMillis()
                    )));
                });
    }

    @Nullable
    public ListenerRegistration syncNotifications(String uid) {
        if (firestore == null || uid == null) return null;
        return firestore.collection("users").document(uid)
                .collection("notifications")
                .orderBy("createdAtMs", Query.Direction.DESCENDING)
                .limit(50)
                .addSnapshotListener((snap, err) -> {
                    if (err != null || snap == null) return;
                    List<NotificationEntity> list = new ArrayList<>();
                    for (DocumentSnapshot doc : snap.getDocuments()) {
                        Long created = doc.getLong("createdAtMs");
                        Boolean read = doc.getBoolean("read");
                        list.add(new NotificationEntity(
                                doc.getId(),
                                uid,
                                doc.getString("title") != null ? doc.getString("title") : "",
                                doc.getString("body") != null ? doc.getString("body") : "",
                                doc.getString("type") != null ? doc.getString("type") : "QUEUE",
                                doc.getString("ticketId"),
                                created != null ? created : System.currentTimeMillis(),
                                Boolean.TRUE.equals(read)
                        ));
                    }
                    executors.db().execute(() -> userDao.upsertNotifications(list));
                });
    }

    public void markNotificationRead(String uid, String notificationId) {
        executors.db().execute(() -> userDao.markNotificationRead(notificationId));
        if (firestore != null && uid != null) {
            firestore.collection("users").document(uid)
                    .collection("notifications").document(notificationId)
                    .update("read", true);
        }
    }

    /**
     * Offline-safe profile update restricted to firestore.rules allowlist fields.
     */
    public void updateProfile(String uid, String displayName, String phone, @Nullable String photoBase64) {
        long nowMs = System.currentTimeMillis();
        String safeName = displayName != null ? displayName.trim() : "";
        String safePhone = phone != null ? phone.trim() : "";
        if (safeName.isEmpty() || safeName.length() > 80 || safePhone.length() > 30) {
            return;
        }
        executors.db().execute(() -> {
            UserEntity existing = userDao.getUserSync(uid);
            String email = existing != null ? existing.email : "";
            String prefs = existing != null ? existing.preferencesJson : "{}";
            String photo = photoBase64 != null ? photoBase64 : (existing != null ? existing.photoBase64 : null);
            userDao.upsertUser(new UserEntity(uid, safeName, email, safePhone, photo, prefs, nowMs));
        });

        Map<String, Object> remote = new HashMap<>();
        remote.put("displayName", safeName);
        remote.put("phone", safePhone);
        if (photoBase64 != null && photoBase64.length() <= 25_000) {
            remote.put("photoBase64", photoBase64);
        }
        remote.put("updatedAt", FieldValue.serverTimestamp());

        if (firestore == null) {
            queueProfileUpdate(uid, safeName, safePhone, photoBase64, nowMs);
            return;
        }
        firestore.collection("users").document(uid).set(remote, SetOptions.merge())
                .addOnSuccessListener(v -> executors.db().execute(() -> pendingActionDao.deleteByTargetKey("profile:" + uid)))
                .addOnFailureListener(e -> {
                    Log.w("UserRepository", "Profile update queued offline: " + e.getMessage());
                    queueProfileUpdate(uid, safeName, safePhone, photoBase64, nowMs);
                });
    }

    /**
     * Safe preferences update matching firestore.rules exact schema allowlist.
     */
    public void updatePreferences(String uid, String language, boolean pushEnabled, String theme) {
        long nowMs = System.currentTimeMillis();
        String safeLang = ("fr".equals(language) || "ar".equals(language)) ? language : "en";
        String safeTheme = ("light".equals(theme) || "dark".equals(theme)) ? theme : "system";

        Map<String, Object> prefs = new HashMap<>();
        prefs.put("language", safeLang);
        prefs.put("notificationsEnabled", pushEnabled);
        prefs.put("pushEnabled", pushEnabled);
        prefs.put("theme", safeTheme);

        String prefsJson = gson.toJson(prefs);
        executors.db().execute(() -> {
            UserEntity existing = userDao.getUserSync(uid);
            String displayName = (existing != null && existing.displayName != null && !existing.displayName.trim().isEmpty())
                    ? existing.displayName.trim() : "User";
            if (existing != null) {
                userDao.upsertUser(new UserEntity(
                        uid, displayName, existing.email, existing.phone,
                        existing.photoBase64, prefsJson, nowMs
                ));
            }

            if (firestore == null) {
                queuePrefsUpdate(uid, prefsJson, nowMs);
                return;
            }
            Map<String, Object> update = new HashMap<>();
            // Include displayName so firestore.rules isValidUser() succeeds even for Console-created accounts lacking users/{uid}
            update.put("displayName", displayName);
            update.put("preferences", prefs);
            update.put("updatedAt", FieldValue.serverTimestamp());
            firestore.collection("users").document(uid).set(update, SetOptions.merge())
                    .addOnSuccessListener(v -> executors.db().execute(() -> pendingActionDao.deleteByTargetKey("prefs:" + uid)))
                    .addOnFailureListener(e -> {
                        Log.w("UserRepository", "Prefs update queued offline: " + e.getMessage());
                        queuePrefsUpdate(uid, prefsJson, nowMs);
                    });
        });
    }

    private void queueProfileUpdate(String uid, String displayName, String phone, @Nullable String photoBase64, long nowMs) {
        executors.db().execute(() -> {
            JsonObject p = new JsonObject();
            p.addProperty("displayName", displayName);
            p.addProperty("phone", phone);
            if (photoBase64 != null) {
                p.addProperty("photoBase64", photoBase64);
            }
            pendingActionDao.upsertCoalesced(new PendingActionEntity(
                    "profile:" + uid, PendingActionType.PROFILE_UPDATE, p.toString(), nowMs, 0
            ));
            SyncScheduler.schedulePendingSync(appContext);
        });
    }

    private void queuePrefsUpdate(String uid, String prefsJson, long nowMs) {
        executors.db().execute(() -> {
            pendingActionDao.upsertCoalesced(new PendingActionEntity(
                    "prefs:" + uid, PendingActionType.PREFS_UPDATE, prefsJson, nowMs, 0
            ));
            SyncScheduler.schedulePendingSync(appContext);
        });
    }
}
