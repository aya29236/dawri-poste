package tn.dawri.poste.data.remote;

import androidx.annotation.Nullable;

import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import tn.dawri.poste.data.local.entity.ServiceRecordEntity;
import tn.dawri.poste.data.local.entity.TicketEntity;
import tn.dawri.poste.domain.model.TicketStatus;

/**
 * Firestore read listeners for owner's private tickets, service records,
 * and sanitized queue view (zero PII). Writes into Room via TicketRepository.
 */
public class TicketFirestoreSource {
    public interface TicketsCallback {
        void onTickets(List<TicketEntity> tickets);
    }

    public interface QueueUpdateCallback {
        void onQueueSnapshot(String queueId, @Nullable List<Map<String, Object>> entries,
                             int activeCounters, int rollingAvgSeconds);
    }

    public interface RecordsCallback {
        void onRecords(List<ServiceRecordEntity> records);
    }

    private static final List<String> ACTIVE_STATUS_NAMES = Arrays.asList(
            "WAITING", "ARRIVAL_REQUIRED", "CHECKED_IN", "CALLED", "IN_SERVICE", "INTERRUPTED"
    );

    @Nullable
    private final FirebaseFirestore firestore;

    public TicketFirestoreSource(@Nullable FirebaseFirestore firestore) {
        this.firestore = firestore;
    }

    public boolean isAvailable() {
        return firestore != null;
    }

    @Nullable
    public ListenerRegistration listenActiveTickets(String uid, TicketsCallback callback) {
        if (firestore == null || uid == null) {
            return null;
        }
        return firestore.collection("tickets")
                .whereEqualTo("ownerUid", uid)
                .whereIn("status", ACTIVE_STATUS_NAMES)
                .limit(10)
                .addSnapshotListener((snap, err) -> {
                    if (err != null || snap == null) {
                        return;
                    }
                    long nowMs = System.currentTimeMillis();
                    List<TicketEntity> out = new ArrayList<>();
                    for (DocumentSnapshot doc : snap.getDocuments()) {
                        out.add(toTicketEntity(doc, nowMs));
                    }
                    callback.onTickets(out);
                });
    }

    @Nullable
    public ListenerRegistration listenSanitizedQueue(String queueId, QueueUpdateCallback callback) {
        if (firestore == null || queueId == null || queueId.isEmpty()) {
            return null;
        }
        return firestore.collection("queues")
                .document(queueId)
                .addSnapshotListener((snap, err) -> {
                    if (err != null || snap == null || !snap.exists()) {
                        return;
                    }
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> entries = (List<Map<String, Object>>) snap.get("entries");
                    Long counters = snap.getLong("activeCounters");
                    Long avgSec = snap.getLong("rollingAvgSeconds");
                    callback.onQueueSnapshot(
                            queueId,
                            entries,
                            counters != null && counters > 0 ? counters.intValue() : 1,
                            avgSec != null && avgSec > 0 ? avgSec.intValue() : 300
                    );
                });
    }

    @Nullable
    public ListenerRegistration listenServiceRecords(String uid, RecordsCallback callback) {
        if (firestore == null || uid == null) {
            return null;
        }
        return firestore.collection("serviceRecords")
                .whereEqualTo("ownerUid", uid)
                .orderBy("endedAtMs", Query.Direction.DESCENDING)
                .limit(50)
                .addSnapshotListener((snap, err) -> {
                    if (err != null || snap == null) {
                        return;
                    }
                    List<ServiceRecordEntity> out = new ArrayList<>();
                    for (DocumentSnapshot doc : snap.getDocuments()) {
                        out.add(toRecordEntity(doc));
                    }
                    callback.onRecords(out);
                });
    }

    private TicketEntity toTicketEntity(DocumentSnapshot doc, long syncedAtMs) {
        Long pos = doc.getLong("queuePosition");
        Long ahead = doc.getLong("peopleAhead");
        Long baseline = doc.getLong("progressBaselineAhead");
        Long eta = doc.getLong("estimatedWaitSeconds");
        Long joined = doc.getLong("joinedAtMs");
        Long window = doc.getLong("windowStartEpoch10s");
        Long checkInDl = doc.getLong("checkInDeadlineAtMs");
        Long recallDl = doc.getLong("recallDeadlineAtMs");
        Long extUntil = doc.getLong("extensionUntilMs");
        Boolean extUsed = doc.getBoolean("extensionUsed");

        return new TicketEntity(
                doc.getId(),
                optStr(doc, "ownerUid"),
                optStr(doc, "branchId"),
                optStr(doc, "branchName"),
                optStr(doc, "serviceId"),
                optStr(doc, "serviceName"),
                optStr(doc, "dateKey"),
                optStr(doc, "code"),
                TicketStatus.fromString(doc.getString("status")),
                pos != null ? pos.intValue() : 1,
                ahead != null ? ahead.intValue() : 0,
                baseline != null ? baseline.intValue() : (ahead != null ? ahead.intValue() : 0),
                eta != null ? eta.intValue() : 0,
                joined != null ? joined : 0L,
                window != null ? window : 0L,
                checkInDl != null ? checkInDl : 0L,
                recallDl != null ? recallDl : 0L,
                Boolean.TRUE.equals(extUsed),
                extUntil != null ? extUntil : 0L,
                doc.getString("counterId"),
                doc.getString("failureReason"),
                syncedAtMs
        );
    }

    private ServiceRecordEntity toRecordEntity(DocumentSnapshot doc) {
        Long joined = doc.getLong("joinedAtMs");
        Long checkedIn = doc.getLong("checkedInAtMs");
        Long called = doc.getLong("calledAtMs");
        Long started = doc.getLong("startedAtMs");
        Long ended = doc.getLong("endedAtMs");
        return new ServiceRecordEntity(
                doc.getId(),
                optStr(doc, "ownerUid"),
                optStr(doc, "referenceCode"),
                optStr(doc, "branchId"),
                optStr(doc, "branchName"),
                optStr(doc, "serviceId"),
                optStr(doc, "serviceName"),
                optStr(doc, "ticketId"),
                optStr(doc, "ticketCode"),
                optStr(doc, "outcome"),
                doc.getString("counterId"),
                doc.getString("failureReason"),
                joined != null ? joined : 0L,
                checkedIn != null ? checkedIn : 0L,
                called != null ? called : 0L,
                started != null ? started : 0L,
                ended != null ? ended : 0L,
                optStr(doc, "signedPayload")
        );
    }

    private static String optStr(DocumentSnapshot doc, String field) {
        String v = doc.getString(field);
        return v != null ? v : "";
    }
}
