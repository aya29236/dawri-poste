package tn.dawri.poste.data.remote;

import android.content.Context;

import androidx.annotation.Nullable;

import com.google.firebase.FirebaseApp;
import com.google.firebase.appcheck.FirebaseAppCheck;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.UserProfileChangeRequest;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.SetOptions;

import java.util.HashMap;
import java.util.Map;

import tn.dawri.poste.core.AppResult;
import tn.dawri.poste.domain.model.AuthSession;
import tn.dawri.poste.domain.model.UserRole;

public class FirebaseAuthSource implements AuthSource {
    private final boolean available;
    @Nullable
    private final FirebaseAuth auth;
    @Nullable
    private final FirebaseFirestore firestore;
    @Nullable
    private final FirebaseAppCheck appCheck;

    public FirebaseAuthSource(Context context, @Nullable FirebaseFirestore firestore) {
        this.available = !FirebaseApp.getApps(context).isEmpty();
        this.auth = available ? FirebaseAuth.getInstance() : null;
        this.firestore = firestore;
        this.appCheck = available ? FirebaseAppCheck.getInstance() : null;
    }

    @Override
    public boolean isAvailable() {
        return available && auth != null;
    }

    @Nullable
    @Override
    public String getCurrentUid() {
        if (!isAvailable() || auth.getCurrentUser() == null) {
            return null;
        }
        return auth.getCurrentUser().getUid();
    }

    @Override
    public void loadCurrentSession(boolean forceRefresh, Callback<AuthSession> callback) {
        if (!isAvailable()) {
            callback.onComplete(AppResult.error("FIREBASE_UNAVAILABLE", "Firebase is not configured yet."));
            return;
        }
        FirebaseUser user = auth.getCurrentUser();
        if (user == null) {
            callback.onComplete(AppResult.success(null));
            return;
        }
        fetchSessionFromUser(user, forceRefresh, callback);
    }

    @Override
    public void signIn(String email, String password, Callback<AuthSession> callback) {
        if (!isAvailable()) {
            callback.onComplete(AppResult.error("FIREBASE_UNAVAILABLE", "Add app/google-services.json first."));
            return;
        }
        auth.signInWithEmailAndPassword(email, password)
                .addOnSuccessListener(res -> {
                    FirebaseUser user = res.getUser();
                    if (user == null) {
                        callback.onComplete(AppResult.error("AUTH_FAILED", "No user returned."));
                        return;
                    }
                    fetchSessionFromUser(user, true, callback);
                })
                .addOnFailureListener(err ->
                        callback.onComplete(AppResult.error("AUTH_FAILED", err.getMessage())));
    }

    @Override
    public void register(String email, String password, String displayName, String phone, Callback<AuthSession> callback) {
        if (!isAvailable()) {
            callback.onComplete(AppResult.error("FIREBASE_UNAVAILABLE", "Add app/google-services.json first."));
            return;
        }
        auth.createUserWithEmailAndPassword(email, password)
                .addOnSuccessListener(res -> {
                    FirebaseUser user = res.getUser();
                    if (user == null) {
                        callback.onComplete(AppResult.error("REGISTER_FAILED", "No user returned."));
                        return;
                    }
                    UserProfileChangeRequest profile = new UserProfileChangeRequest.Builder()
                            .setDisplayName(displayName)
                            .build();
                    user.updateProfile(profile);
                    createInitialProfileDoc(user.getUid(), email, displayName, phone);
                    fetchSessionFromUser(user, true, callback);
                })
                .addOnFailureListener(err ->
                        callback.onComplete(AppResult.error("REGISTER_FAILED", err.getMessage())));
    }

    private void createInitialProfileDoc(String uid, String email, String displayName, String phone) {
        if (firestore == null) {
            return;
        }
        Map<String, Object> doc = new HashMap<>();
        doc.put("displayName", displayName);
        doc.put("email", email);
        if (phone != null && !phone.trim().isEmpty()) {
            doc.put("phone", phone.trim());
        }
        Map<String, Object> prefs = new HashMap<>();
        prefs.put("language", "en");
        prefs.put("notificationsEnabled", true);
        prefs.put("pushEnabled", true);
        prefs.put("theme", "system");
        doc.put("preferences", prefs);
        doc.put("updatedAt", FieldValue.serverTimestamp());
        firestore.collection("users").document(uid).set(doc, SetOptions.merge());
    }

    private void fetchSessionFromUser(FirebaseUser user, boolean forceRefresh, Callback<AuthSession> callback) {
        user.getIdToken(forceRefresh)
                .addOnSuccessListener(tokenResult -> {
                    Map<String, Object> claims = tokenResult.getClaims();
                    Object roleObj = claims.get("role");
                    Object branchObj = claims.get("branchId");
                    UserRole role = UserRole.fromClaim(roleObj instanceof String ? (String) roleObj : null);
                    String branchId = branchObj instanceof String ? (String) branchObj : null;
                    String displayName = user.getDisplayName() != null && !user.getDisplayName().isEmpty()
                            ? user.getDisplayName()
                            : (user.getEmail() != null ? user.getEmail() : "User");
                    callback.onComplete(AppResult.success(
                            new AuthSession(user.getUid(), user.getEmail(), displayName, role, branchId)
                    ));
                })
                .addOnFailureListener(err ->
                        callback.onComplete(AppResult.error("TOKEN_ERROR", err.getMessage())));
    }

    @Override
    public void getIdToken(boolean forceRefresh, Callback<String> callback) {
        if (!isAvailable() || auth.getCurrentUser() == null) {
            callback.onComplete(AppResult.error("UNAUTHENTICATED", "Not signed in."));
            return;
        }
        auth.getCurrentUser().getIdToken(forceRefresh)
                .addOnSuccessListener(result -> callback.onComplete(AppResult.success(result.getToken())))
                .addOnFailureListener(err -> callback.onComplete(AppResult.error("TOKEN_ERROR", err.getMessage())));
    }

    @Override
    public void getAppCheckToken(boolean forceRefresh, Callback<String> callback) {
        if (appCheck == null) {
            callback.onComplete(AppResult.error("APP_CHECK_UNAVAILABLE", "Firebase App Check unavailable."));
            return;
        }
        appCheck.getAppCheckToken(forceRefresh)
                .addOnSuccessListener(token -> callback.onComplete(AppResult.success(token.getToken())))
                .addOnFailureListener(err -> callback.onComplete(AppResult.error("APP_CHECK_ERROR", err.getMessage())));
    }

    @Override
    public void signOut() {
        if (isAvailable()) {
            auth.signOut();
        }
    }
}
