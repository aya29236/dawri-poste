package tn.dawri.poste.ui.auth;

import android.util.Patterns;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import tn.dawri.poste.core.UiState;
import tn.dawri.poste.data.repository.AuthRepository;
import tn.dawri.poste.domain.model.AuthSession;

public class AuthViewModel extends ViewModel {
    private final AuthRepository authRepository;
    private final MutableLiveData<UiState<AuthSession>> authState = new MutableLiveData<>(UiState.idle());

    public AuthViewModel(AuthRepository authRepository) {
        this.authRepository = authRepository;
    }

    public boolean isFirebaseConfigured() {
        return authRepository.isFirebaseConfigured();
    }

    public LiveData<AuthSession> observeSession() {
        return authRepository.observeSession();
    }

    public LiveData<UiState<AuthSession>> observeAuthState() {
        return authState;
    }

    public void checkExistingSession() {
        if (!authRepository.isFirebaseConfigured()) {
            authState.setValue(UiState.idle());
            return;
        }
        authState.setValue(UiState.loading());
        authRepository.restoreSession(res -> {
            if (res.isSuccess()) {
                authState.postValue(UiState.success(res.data));
            } else {
                authState.postValue(UiState.idle());
            }
        });
    }

    public void signIn(String email, String password) {
        if (email == null || email.trim().isEmpty() || password == null || password.isEmpty()) {
            authState.setValue(UiState.error("EMPTY_FIELDS"));
            return;
        }
        if (!Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()) {
            authState.setValue(UiState.error("INVALID_EMAIL"));
            return;
        }
        authState.setValue(UiState.loading());
        authRepository.signIn(email.trim(), password, res -> {
            if (res.isSuccess()) {
                authState.postValue(UiState.success(res.data));
            } else {
                authState.postValue(UiState.error(res.errorMessage != null ? res.errorMessage : "Sign-in failed."));
            }
        });
    }

    public void register(String fullName, String email, String phone, String password) {
        if (fullName == null || fullName.trim().isEmpty()
                || email == null || email.trim().isEmpty()
                || password == null || password.isEmpty()) {
            authState.setValue(UiState.error("EMPTY_FIELDS"));
            return;
        }
        if (!Patterns.EMAIL_ADDRESS.matcher(email.trim()).matches()) {
            authState.setValue(UiState.error("INVALID_EMAIL"));
            return;
        }
        if (password.length() < 6) {
            authState.setValue(UiState.error("SHORT_PASSWORD"));
            return;
        }
        authState.setValue(UiState.loading());
        authRepository.register(email.trim(), password, fullName.trim(), phone, res -> {
            if (res.isSuccess()) {
                authState.postValue(UiState.success(res.data));
            } else {
                authState.postValue(UiState.error(res.errorMessage != null ? res.errorMessage : "Registration failed."));
            }
        });
    }

    public void clearState() {
        authState.setValue(UiState.idle());
    }

    public void signOut() {
        authRepository.signOut();
        authState.setValue(UiState.idle());
    }
}
