package tn.dawri.poste.work;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.SetOptions;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import tn.dawri.poste.DawriPosteApp;
import tn.dawri.poste.core.AppContainer;
import tn.dawri.poste.data.local.dao.PendingActionDao;
import tn.dawri.poste.data.local.entity.PendingActionEntity;
import tn.dawri.poste.domain.model.PendingActionType;

/**
 * Syncs ONLY safe, coalesced PendingAction rows:
 * FAVORITE_ADD, FAVORITE_REMOVE, PROFILE_UPDATE, PREFS_UPDATE.
 * Never processes queue/ticket/agent actions.
 */
public class SyncPendingActionsWorker extends Worker {
    private static final int MAX_RETRIES = 5;

    public SyncPendingActionsWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    @NonNull
    @Override
    public Result doWork() {
        AppContainer container = ((DawriPosteApp) getApplicationContext()).getContainer();
        FirebaseFirestore firestore = container.firestore();
        String uid = container.authSource().getCurrentUid();
        if (firestore == null || uid == null) {
            return Result.success();
        }

        PendingActionDao dao = container.database().pendingActionDao();
        List<PendingActionEntity> pending = dao.getAllPendingSync();
        if (pending == null || pending.isEmpty()) {
            return Result.success();
        }

        boolean needsRetry = false;
        for (PendingActionEntity item : pending) {
            try {
                boolean ok = executeAction(firestore, uid, item);
                if (ok) {
                    dao.deleteById(item.id);
                } else {
                    dao.incrementRetry(item.id);
                    if (item.retryCount + 1 < MAX_RETRIES) {
                        needsRetry = true;
                    }
                }
            } catch (Exception e) {
                Log.w("SyncWorker", "Sync failed for " + item.targetKey + " (" + item.actionType + "): " + e.getMessage());
                dao.incrementRetry(item.id);
                if (item.retryCount + 1 < MAX_RETRIES) {
                    needsRetry = true;
                }
            }
        }
        return needsRetry ? Result.retry() : Result.success();
    }

    private boolean executeAction(FirebaseFirestore firestore, String uid, PendingActionEntity item) throws Exception {
        JsonObject payload = JsonParser.parseString(item.payloadJson != null ? item.payloadJson : "{}").getAsJsonObject();
        PendingActionType type = item.actionType;

        if (type == PendingActionType.FAVORITE_ADD) {
            String branchId = optStr(payload, "branchId");
            if (branchId.isEmpty()) return true;
            Map<String, Object> body = new HashMap<>();
            body.put("branchId", branchId);
            body.put("addedAt", FieldValue.serverTimestamp());
            Tasks.await(firestore.collection("users").document(uid)
                    .collection("favorites").document(branchId).set(body), 15, TimeUnit.SECONDS);
            return true;
        }

        if (type == PendingActionType.FAVORITE_REMOVE) {
            String branchId = optStr(payload, "branchId");
            if (branchId.isEmpty()) return true;
            Tasks.await(firestore.collection("users").document(uid)
                    .collection("favorites").document(branchId).delete(), 15, TimeUnit.SECONDS);
            return true;
        }

        if (type == PendingActionType.PROFILE_UPDATE) {
            Map<String, Object> update = new HashMap<>();
            String displayName = optStr(payload, "displayName");
            update.put("displayName", displayName.isEmpty() ? "User" : displayName);
            if (payload.has("phone")) update.put("phone", payload.get("phone").getAsString());
            if (payload.has("photoBase64") && !payload.get("photoBase64").isJsonNull()) {
                update.put("photoBase64", payload.get("photoBase64").getAsString());
            }
            update.put("updatedAt", FieldValue.serverTimestamp());
            Tasks.await(firestore.collection("users").document(uid).set(update, SetOptions.merge()), 15, TimeUnit.SECONDS);
            return true;
        }

        if (type == PendingActionType.PREFS_UPDATE) {
            AppContainer container = ((DawriPosteApp) getApplicationContext()).getContainer();
            tn.dawri.poste.data.local.entity.UserEntity existing = container.database().userDao().getUserSync(uid);
            String displayName = (existing != null && existing.displayName != null && !existing.displayName.trim().isEmpty())
                    ? existing.displayName.trim() : "User";

            Map<String, Object> prefs = new HashMap<>();
            for (Map.Entry<String, JsonElement> entry : payload.entrySet()) {
                JsonElement v = entry.getValue();
                if (v.isJsonPrimitive()) {
                    if (v.getAsJsonPrimitive().isBoolean()) prefs.put(entry.getKey(), v.getAsBoolean());
                    else if (v.getAsJsonPrimitive().isNumber()) prefs.put(entry.getKey(), v.getAsInt());
                    else prefs.put(entry.getKey(), v.getAsString());
                }
            }
            Map<String, Object> update = new HashMap<>();
            update.put("displayName", displayName);
            update.put("preferences", prefs);
            update.put("updatedAt", FieldValue.serverTimestamp());
            Tasks.await(firestore.collection("users").document(uid).set(update, SetOptions.merge()), 15, TimeUnit.SECONDS);
            return true;
        }

        return true;
    }

    private static String optStr(JsonObject obj, String key) {
        return obj.has(key) && !obj.get(key).isJsonNull() ? obj.get(key).getAsString() : "";
    }
}
