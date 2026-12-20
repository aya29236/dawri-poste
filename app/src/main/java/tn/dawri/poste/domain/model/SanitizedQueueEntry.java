package tn.dawri.poste.domain.model;

import androidx.annotation.Nullable;

/**
 * STRICTLY SANITIZED queue entry shown to agents — ticket codes & statuses ONLY.
 * Zero ownerUid, zero customer name/phone, zero coordinates.
 */
public class SanitizedQueueEntry {
    public final String ticketId;
    public final String code;
    public final TicketStatus status;
    public final int position;
    public final int peopleAhead;
    @Nullable
    public final String counterId;
    public final long recallDeadlineAtMs;

    public SanitizedQueueEntry(String ticketId, String code, TicketStatus status, int position,
                               int peopleAhead, @Nullable String counterId, long recallDeadlineAtMs) {
        this.ticketId = ticketId;
        this.code = code;
        this.status = status;
        this.position = position;
        this.peopleAhead = peopleAhead;
        this.counterId = counterId;
        this.recallDeadlineAtMs = recallDeadlineAtMs;
    }
}
