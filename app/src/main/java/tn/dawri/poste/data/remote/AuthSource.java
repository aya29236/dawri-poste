package tn.dawri.poste.data.remote;

import androidx.annotation.Nullable;

import tn.dawri.poste.core.AppResult;
import tn.dawri.poste.domain.model.AuthSession;

public interface AuthSource {
    interface Callback<T> {
        void onComplete(AppResult<T> result);
    }

    boolean isAvailable();

    @Nullable
    String getCurrentUid();

    void loadCurrentSession(boolean forceRefresh, Callback<AuthSession> callback);

    void signIn(String email, String password, Callback<AuthSession> callback);

    void register(String email, String password, String displayName, String phone, Callback<AuthSession> callback);

    void getIdToken(boolean forceRefresh, Callback<String> callback);

    void getAppCheckToken(boolean forceRefresh, Callback<String> callback);

    void signOut();
}
