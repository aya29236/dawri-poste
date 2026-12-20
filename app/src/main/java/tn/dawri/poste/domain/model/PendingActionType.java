package tn.dawri.poste.domain.model;

/**
 * STRICT offline queue scope: only safe, coalescible profile/favorite/preference operations.
 * NEVER enqueue ticket join, check-in, extension, cancel, or agent operations here.
 */
public enum PendingActionType {
    FAVORITE_ADD,
    FAVORITE_REMOVE,
    PROFILE_UPDATE,
    PREFS_UPDATE
}
