package tn.dawri.poste.data.remote;

import androidx.annotation.Nullable;

import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import tn.dawri.poste.domain.model.SanitizedQueueEntry;
import tn.dawri.poste.domain.model.TicketStatus;

/**
 * Reads ONLY the agent's assigned branch sanitized queue view (queues/{branchId_serviceId_date}).
 * NEVER reads tickets/{ticketId} containing ownerUid or customer coordinates.
 */
public class AgentFirestoreSource {
    public interface QueueCallback {
        void onQueue(List<SanitizedQueueEntry> entries);
    }

    @Nullable
    private final FirebaseFirestore firestore;

    public AgentFirestoreSource(@Nullable FirebaseFirestore firestore) {
        this.firestore = firestore;
    }

    @Nullable
    public ListenerRegistration listenSanitizedQueue(String queueId, QueueCallback callback) {
        if (firestore == null || queueId == null || queueId.isEmpty()) {
            return null;
        }
        return firestore.collection("queues")
                .document(queueId)
                .addSnapshotListener((snap, err) -> {
                    if (err != null || snap == null || !snap.exists()) {
                        callback.onQueue(new ArrayList<>());
                        return;
                    }
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> raw = (List<Map<String, Object>>) snap.get("entries");
                    List<SanitizedQueueEntry> out = new ArrayList<>();
                    if (raw != null) {
                        for (Map<String, Object> m : raw) {
                            String ticketId = asStr(m.get("ticketId"));
                            String code = asStr(m.get("code"));
                            TicketStatus st = TicketStatus.fromString(asStr(m.get("status")));
                            int pos = toInt(m.get("position"), out.size() + 1);
                            int ahead = toInt(m.get("peopleAhead"), out.size());
                            String counter = asStr(m.get("counterId"));
                            long recallDl = toLong(m.get("recallDeadlineAtMs"), 0L);
                            out.add(new SanitizedQueueEntry(ticketId, code, st, pos, ahead, counter, recallDl));
                        }
                    }
                    callback.onQueue(out);
                });
    }

    private static String asStr(Object o) { return o instanceof String ? (String) o : ""; }
    private static int toInt(Object o, int def) { return o instanceof Number ? ((Number) o).intValue() : def; }
    private static long toLong(Object o, long def) { return o instanceof Number ? ((Number) o).longValue() : def; }
}
