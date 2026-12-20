package tn.dawri.poste.domain.model;

/**
 * Roles are sourced strictly from Firebase Auth custom claims, never client-writable docs.
 */
public enum UserRole {
    CUSTOMER("customer"),
    AGENT("agent"),
    ADMIN("admin");

    private final String claimValue;

    UserRole(String claimValue) {
        this.claimValue = claimValue;
    }

    public String getClaimValue() {
        return claimValue;
    }

    public static UserRole fromClaim(String raw) {
        if ("admin".equals(raw)) {
            return ADMIN;
        }
        if ("agent".equals(raw)) {
            return AGENT;
        }
        return CUSTOMER;
    }
}
