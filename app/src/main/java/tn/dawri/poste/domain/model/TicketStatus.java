package tn.dawri.poste.domain.model;

public enum TicketStatus {
    WAITING,
    ARRIVAL_REQUIRED,
    CHECKED_IN,
    CALLED,
    IN_SERVICE,
    COMPLETED,
    CANCELLED,
    NO_SHOW,
    FAILED,
    INTERRUPTED;

    public boolean isActive() {
        return this == WAITING
                || this == ARRIVAL_REQUIRED
                || this == CHECKED_IN
                || this == CALLED
                || this == IN_SERVICE
                || this == INTERRUPTED;
    }

    public static TicketStatus fromString(String raw) {
        if (raw == null) {
            return WAITING;
        }
        try {
            return TicketStatus.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            return WAITING;
        }
    }
}
