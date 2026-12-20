package tn.dawri.poste.data.repository;

import androidx.annotation.Nullable;

import com.google.firebase.firestore.ListenerRegistration;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.List;

import tn.dawri.poste.core.AppResult;
import tn.dawri.poste.data.remote.AgentFirestoreSource;
import tn.dawri.poste.data.remote.QueueApiSource;
import tn.dawri.poste.domain.model.ServiceStatus;

/**
 * Wraps agent-only Vercel serverless endpoints.
 * No reorder, delete, priority, or pause controls exist by design.
 */
public class AgentRepository {
    private final AgentFirestoreSource firestoreSource;
    private final QueueApiSource api;

    public AgentRepository(AgentFirestoreSource firestoreSource, QueueApiSource api) {
        this.firestoreSource = firestoreSource;
        this.api = api;
    }

    @Nullable
    public ListenerRegistration listenSanitizedQueue(String queueId, AgentFirestoreSource.QueueCallback callback) {
        return firestoreSource.listenSanitizedQueue(queueId, callback);
    }

    public AppResult<JsonObject> callNext(String branchId, String serviceId, String counterId) {
        JsonObject body = new JsonObject();
        body.addProperty("branchId", branchId);
        body.addProperty("serviceId", serviceId);
        body.addProperty("counterId", counterId);
        return api.post("/api/queue/call-next", body, null);
    }

    public AppResult<JsonObject> startService(String branchId, String ticketId) {
        JsonObject body = new JsonObject();
        body.addProperty("branchId", branchId);
        body.addProperty("ticketId", ticketId);
        return api.post("/api/queue/start", body, null);
    }

    public AppResult<JsonObject> completeService(String branchId, String ticketId, String outcome, @Nullable String reason) {
        JsonObject body = new JsonObject();
        body.addProperty("branchId", branchId);
        body.addProperty("ticketId", ticketId);
        body.addProperty("outcome", outcome);
        if (reason != null && !reason.trim().isEmpty()) {
            body.addProperty("reason", reason.trim());
        }
        return api.post("/api/queue/complete", body, null);
    }

    public AppResult<JsonObject> markAbsent(String branchId, String ticketId) {
        JsonObject body = new JsonObject();
        body.addProperty("branchId", branchId);
        body.addProperty("ticketId", ticketId);
        return api.post("/api/queue/absent", body, null);
    }

    public AppResult<JsonObject> publishServiceStatus(String branchId, String serviceId,
                                                      ServiceStatus status, List<ServiceStatus> slots) {
        JsonObject body = new JsonObject();
        body.addProperty("branchId", branchId);
        body.addProperty("serviceId", serviceId);
        body.addProperty("status", status.name());
        JsonArray arr = new JsonArray();
        for (ServiceStatus s : slots) {
            arr.add(s.name());
        }
        body.add("timelineSlots", arr);
        return api.post("/api/branch/status", body, null);
    }

    public AppResult<JsonObject> reportIncident(String branchId, @Nullable String serviceId,
                                                String severity, String message) {
        JsonObject body = new JsonObject();
        body.addProperty("branchId", branchId);
        if (serviceId != null && !serviceId.isEmpty()) {
            body.addProperty("serviceId", serviceId);
        }
        body.addProperty("severity", severity);
        body.addProperty("message", message);
        return api.post("/api/branch/incident", body, null);
    }

    public AppResult<JsonObject> tickQueue(String queueId) {
        JsonObject body = new JsonObject();
        body.addProperty("queueId", queueId);
        return api.post("/api/queue/tick", body, null);
    }
}
