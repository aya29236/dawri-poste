package tn.dawri.poste.data.repository;

import android.location.Location;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;

import com.google.firebase.firestore.ListenerRegistration;
import com.google.gson.JsonObject;

import java.util.List;
import java.util.Map;

import tn.dawri.poste.core.AppResult;
import tn.dawri.poste.core.ExecutorProvider;
import tn.dawri.poste.core.LocationCompatHelper;
import tn.dawri.poste.data.local.dao.TicketDao;
import tn.dawri.poste.data.local.entity.ServiceRecordEntity;
import tn.dawri.poste.data.local.entity.TicketEntity;
import tn.dawri.poste.data.remote.QueueApiSource;
import tn.dawri.poste.data.remote.TicketFirestoreSource;
import tn.dawri.poste.domain.model.TicketStatus;

/**
 * Coordinates Vercel transactional ticket API calls and Firestore live listeners -> Room SQLite.
 * NEVER queues ticket/queue mutations offline — internet is required.
 */
public class TicketRepository {
    private final TicketDao ticketDao;
    private final TicketFirestoreSource firestoreSource;
    private final QueueApiSource api;
    private final ExecutorProvider executors;

    public TicketRepository(TicketDao ticketDao, TicketFirestoreSource firestoreSource,
                            QueueApiSource api, ExecutorProvider executors) {
        this.ticketDao = ticketDao;
        this.firestoreSource = firestoreSource;
        this.api = api;
        this.executors = executors;
    }

    public LiveData<List<TicketEntity>> observeActiveTickets(String uid) {
        return ticketDao.observeActiveTickets(uid);
    }

    public LiveData<TicketEntity> observeTicket(String ticketId) {
        return ticketDao.observeTicket(ticketId);
    }

    public LiveData<List<ServiceRecordEntity>> observeServiceRecords(String uid) {
        return ticketDao.observeServiceRecords(uid);
    }

    @Nullable
    public ListenerRegistration syncActiveTickets(String uid) {
        return firestoreSource.listenActiveTickets(uid, tickets ->
                executors.db().execute(() -> ticketDao.replaceActiveTickets(uid, tickets))
        );
    }

    @Nullable
    public ListenerRegistration syncServiceRecords(String uid) {
        return firestoreSource.listenServiceRecords(uid, records ->
                executors.db().execute(() -> {
                    if (records != null && !records.isEmpty()) {
                        ticketDao.upsertRecords(records);
                    }
                })
        );
    }

    @Nullable
    public ListenerRegistration syncQueueForTicket(TicketEntity ticket) {
        if (ticket == null) {
            return null;
        }
        String queueId = ticket.branchId + "_" + ticket.serviceId + "_" + ticket.dateKey;
        return firestoreSource.listenSanitizedQueue(queueId, (qId, entries, activeCounters, rollingAvgSec) -> {
            if (entries == null) {
                return;
            }
            for (Map<String, Object> entry : entries) {
                Object tid = entry.get("ticketId");
                if (ticket.ticketId.equals(tid)) {
                    int pos = toInt(entry.get("position"), ticket.queuePosition);
                    int ahead = toInt(entry.get("peopleAhead"), ticket.peopleAhead);
                    int etaSec = Math.max(0, Math.round((ahead / (float) Math.max(1, activeCounters)) * rollingAvgSec));
                    TicketStatus st = TicketStatus.fromString(asStr(entry.get("status")));
                    long checkInDl = toLong(entry.get("checkInDeadlineAtMs"), 0L);
                    long recallDl = toLong(entry.get("recallDeadlineAtMs"), 0L);
                    long extUntil = toLong(entry.get("extensionUntilMs"), 0L);
                    String counterId = asStr(entry.get("counterId"));
                    String code = asStr(entry.get("code"));

                    executors.db().execute(() -> {
                        // Read the latest row so we never overwrite extensionUsed / peopleAheadBaseline with a stale snapshot
                        TicketEntity latest = ticketDao.getTicketSync(ticket.ticketId);
                        TicketEntity base = latest != null ? latest : ticket;
                        TicketEntity updated = new TicketEntity(
                                base.ticketId,
                                base.ownerUid,
                                base.branchId,
                                base.branchName,
                                base.serviceId,
                                base.serviceName,
                                base.dateKey,
                                code != null && !code.isEmpty() ? code : base.code,
                                st,
                                pos,
                                ahead,
                                base.peopleAheadBaseline,
                                etaSec,
                                base.joinedAtMs,
                                base.windowStartEpoch10s,
                                checkInDl > 0 ? checkInDl : base.checkInDeadlineAtMs,
                                recallDl,
                                base.extensionUsed,
                                extUntil > 0 ? extUntil : base.extensionUntilMs,
                                counterId != null && !counterId.isEmpty() ? counterId : base.counterId,
                                base.failureReason,
                                System.currentTimeMillis()
                        );
                        ticketDao.upsertTicket(updated);
                    });
                    return;
                }
            }
        });
    }

    public AppResult<JsonObject> joinTicket(String branchId, String serviceId,
                                            @Nullable Location location, @Nullable String idempotencyKey) {
        JsonObject body = new JsonObject();
        body.addProperty("branchId", branchId);
        body.addProperty("serviceId", serviceId);
        if (location != null && !LocationCompatHelper.isMock(location)) {
            JsonObject locObj = new JsonObject();
            locObj.addProperty("lat", location.getLatitude());
            locObj.addProperty("lng", location.getLongitude());
            locObj.addProperty("accuracyMeters", location.getAccuracy());
            locObj.addProperty("isMock", false);
            locObj.addProperty("fixTimestampMs", location.getTime());
            body.add("location", locObj);
        }
        AppResult<JsonObject> res = api.post("/api/queue/join", body, idempotencyKey);
        if (res.isSuccess() && res.data != null) {
            cacheTicketFromJson(res.data);
        }
        return res;
    }

    public AppResult<JsonObject> checkIn(String ticketId, String qrPayload, Location location) {
        JsonObject body = new JsonObject();
        body.addProperty("ticketId", ticketId);
        body.addProperty("qrPayload", qrPayload);

        JsonObject locObj = new JsonObject();
        locObj.addProperty("lat", location.getLatitude());
        locObj.addProperty("lng", location.getLongitude());
        locObj.addProperty("accuracyMeters", location.hasAccuracy() ? location.getAccuracy() : 0f);
        locObj.addProperty("isMock", LocationCompatHelper.isMock(location));
        locObj.addProperty("fixTimestampMs", location.getTime());
        body.add("location", locObj);

        AppResult<JsonObject> res = api.post("/api/queue/checkin", body, null);
        if (res.isSuccess() && res.data != null) {
            executors.db().execute(() -> {
                // Status will also sync immediately via Firestore listener
            });
        }
        return res;
    }

    public AppResult<JsonObject> extend(String ticketId, int minutes) {
        JsonObject body = new JsonObject();
        body.addProperty("ticketId", ticketId);
        body.addProperty("minutes", minutes);
        AppResult<JsonObject> res = api.post("/api/queue/extend", body, null);
        if (res.isSuccess() && res.data != null) {
            JsonObject d = res.data;
            String newCode = optStr(d, "code");
            long extUntil = optLong(d, "extensionUntilMs", System.currentTimeMillis() + minutes * 60_000L);
            int pos = optInt(d, "queuePosition", 1);
            int ahead = optInt(d, "peopleAhead", 0);
            executors.db().execute(() ->
                    ticketDao.applyExtension(ticketId, newCode, extUntil, pos, ahead, System.currentTimeMillis())
            );
        }
        return res;
    }

    public AppResult<JsonObject> cancel(String ticketId) {
        JsonObject body = new JsonObject();
        body.addProperty("ticketId", ticketId);
        AppResult<JsonObject> res = api.post("/api/queue/cancel", body, null);
        if (res.isSuccess()) {
            executors.db().execute(() ->
                    ticketDao.updateTicketStatus(ticketId, TicketStatus.CANCELLED, System.currentTimeMillis())
            );
        }
        return res;
    }

    public void tickQueue(String queueId) {
        if (queueId == null || queueId.isEmpty()) {
            return;
        }
        executors.io().execute(() -> {
            JsonObject body = new JsonObject();
            body.addProperty("queueId", queueId);
            api.post("/api/queue/tick", body, null);
        });
    }

    private void cacheTicketFromJson(JsonObject o) {
        String ticketId = optStr(o, "ticketId");
        if (ticketId.isEmpty()) {
            return;
        }
        TicketEntity entity = new TicketEntity(
                ticketId,
                optStr(o, "ownerUid"),
                optStr(o, "branchId"),
                optStr(o, "branchName"),
                optStr(o, "serviceId"),
                optStr(o, "serviceName"),
                optStr(o, "dateKey"),
                optStr(o, "code"),
                TicketStatus.fromString(optStr(o, "status")),
                optInt(o, "queuePosition", 1),
                optInt(o, "peopleAhead", 0),
                optInt(o, "progressBaselineAhead", optInt(o, "peopleAhead", 0)),
                optInt(o, "estimatedWaitSeconds", 0),
                optLong(o, "joinedAtMs", System.currentTimeMillis()),
                optLong(o, "windowStartEpoch10s", 0L),
                optLong(o, "checkInDeadlineAtMs", 0L),
                optLong(o, "recallDeadlineAtMs", 0L),
                o.has("extensionUsed") && o.get("extensionUsed").getAsBoolean(),
                optLong(o, "extensionUntilMs", 0L),
                o.has("counterId") && !o.get("counterId").isJsonNull() ? o.get("counterId").getAsString() : null,
                null,
                System.currentTimeMillis()
        );
        executors.db().execute(() -> ticketDao.upsertTicket(entity));
    }

    private static String optStr(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    private static int optInt(JsonObject o, String k, int def) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsInt() : def;
    }

    private static long optLong(JsonObject o, String k, long def) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsLong() : def;
    }

    private static int toInt(Object o, int def) {
        return o instanceof Number ? ((Number) o).intValue() : def;
    }

    private static long toLong(Object o, long def) {
        return o instanceof Number ? ((Number) o).longValue() : def;
    }

    @Nullable
    private static String asStr(Object o) {
        return o instanceof String ? (String) o : null;
    }
}
