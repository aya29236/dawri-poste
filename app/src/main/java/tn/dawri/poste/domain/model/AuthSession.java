package tn.dawri.poste.domain.model;

import androidx.annotation.Nullable;

public class AuthSession {
    private final String uid;
    private final String email;
    private final String displayName;
    private final UserRole role;
    @Nullable
    private final String branchId;

    public AuthSession(String uid, String email, String displayName, UserRole role, @Nullable String branchId) {
        this.uid = uid;
        this.email = email;
        this.displayName = displayName;
        this.role = role;
        this.branchId = branchId;
    }

    public String getUid() {
        return uid;
    }

    public String getEmail() {
        return email;
    }

    public String getDisplayName() {
        return displayName;
    }

    public UserRole getRole() {
        return role;
    }

    @Nullable
    public String getBranchId() {
        return branchId;
    }
}
