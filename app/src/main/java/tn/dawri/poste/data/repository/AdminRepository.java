package tn.dawri.poste.data.repository;

import androidx.annotation.Nullable;

import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

import tn.dawri.poste.core.AppResult;
import tn.dawri.poste.data.remote.QueueApiSource;

/**
 * Admin operations routed through Vercel for guaranteed audit logging,
 * plus bounded (.limit(50)) read listeners for incidents and auditLogs.
 */
public class AdminRepository {
    public static final class AdminItem {
        public final String id;
        public final String title;
        public final String subtitle;
        public final String badge;
        public final long atMs;

        public AdminItem(String id, String title, String subtitle, String badge, long atMs) {
            this.id = id;
            this.title = title;
            this.subtitle = subtitle;
            this.badge = badge;
            this.atMs = atMs;
        }
    }

    public interface ItemsCallback {
        void onItems(List<AdminItem> items);
    }

    @Nullable
    private final FirebaseFirestore firestore;
    private final QueueApiSource api;

    public AdminRepository(@Nullable FirebaseFirestore firestore, QueueApiSource api) {
        this.firestore = firestore;
        this.api = api;
    }

    public AppResult<JsonObject> fetchUsers() {
        return api.get("/api/admin/users");
    }

    public AppResult<JsonObject> setUserDisabled(String uid, boolean disabled, String reason) {
        JsonObject body = new JsonObject();
        body.addProperty("uid", uid);
        body.addProperty("disabled", disabled);
        body.addProperty("reason", reason);
        return api.post("/api/admin/users", body, null);
    }

    public AppResult<JsonObject> setUserRole(String uid, String role, @Nullable String branchId) {
        JsonObject body = new JsonObject();
        body.addProperty("uid", uid);
        body.addProperty("role", role);
        if (branchId != null && !branchId.isEmpty()) {
            body.addProperty("branchId", branchId);
        }
        return api.post("/api/admin/roles", body, null);
    }

    public void fetchIncidents(ItemsCallback callback) {
        if (firestore == null) {
            callback.onItems(new ArrayList<>());
            return;
        }
        firestore.collection("incidents")
                .orderBy("createdAtMs", Query.Direction.DESCENDING)
                .limit(50)
                .get()
                .addOnSuccessListener(snap -> {
                    List<AdminItem> out = new ArrayList<>();
                    for (DocumentSnapshot d : snap.getDocuments()) {
                        Long at = d.getLong("createdAtMs");
                        String type = d.getString("type");
                        String sev = d.getString("severity");
                        String msg = d.getString("message");
                        String branch = d.getString("branchId");
                        out.add(new AdminItem(
                                d.getId(),
                                (type != null ? type : "INCIDENT") + " · " + (branch != null ? branch : ""),
                                msg != null ? msg : "",
                                sev != null ? sev : "MEDIUM",
                                at != null ? at : 0L
                        ));
                    }
                    callback.onItems(out);
                })
                .addOnFailureListener(e -> callback.onItems(new ArrayList<>()));
    }

    public void fetchAuditLogs(ItemsCallback callback) {
        if (firestore == null) {
            callback.onItems(new ArrayList<>());
            return;
        }
        firestore.collection("auditLogs")
                .orderBy("atMs", Query.Direction.DESCENDING)
                .limit(50)
                .get()
                .addOnSuccessListener(snap -> {
                    List<AdminItem> out = new ArrayList<>();
                    for (DocumentSnapshot d : snap.getDocuments()) {
                        Long at = d.getLong("atMs");
                        String action = d.getString("action");
                        String actorRole = d.getString("actorRole");
                        String target = d.getString("targetId");
                        String reason = d.getString("reason");
                        String subtitle = "Target: " + (target != null ? target : "-")
                                + (reason != null && !reason.isEmpty() ? "\n" + reason : "");
                        out.add(new AdminItem(
                                d.getId(),
                                action != null ? action : "LOG",
                                subtitle,
                                actorRole != null ? actorRole.toUpperCase() : "SYSTEM",
                                at != null ? at : 0L
                        ));
                    }
                    callback.onItems(out);
                })
                .addOnFailureListener(e -> callback.onItems(new ArrayList<>()));
    }
}
