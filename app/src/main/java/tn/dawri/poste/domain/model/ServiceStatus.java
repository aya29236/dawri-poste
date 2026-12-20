package tn.dawri.poste.domain.model;

public enum ServiceStatus {
    AVAILABLE,
    LIMITED,
    UNAVAILABLE,
    UNCONFIRMED;

    public static ServiceStatus fromString(String raw) {
        if (raw == null) {
            return UNCONFIRMED;
        }
        try {
            return ServiceStatus.valueOf(raw.trim().toUpperCase());
        } catch (IllegalArgumentException ignored) {
            return UNCONFIRMED;
        }
    }
}
