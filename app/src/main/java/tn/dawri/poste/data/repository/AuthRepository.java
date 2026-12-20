package tn.dawri.poste.data.repository;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import tn.dawri.poste.core.AppResult;
import tn.dawri.poste.core.ExecutorProvider;
import tn.dawri.poste.data.local.dao.PendingActionDao;
import tn.dawri.poste.data.local.dao.TicketDao;
import tn.dawri.poste.data.local.dao.UserDao;
import tn.dawri.poste.data.local.entity.UserEntity;
import tn.dawri.poste.data.remote.AuthSource;
import tn.dawri.poste.domain.model.AuthSession;

public class AuthRepository {
    private final AuthSource authSource;
    private final UserDao userDao;
    private final TicketDao ticketDao;
    private final PendingActionDao pendingActionDao;
    private final ExecutorProvider executors;
    private final MutableLiveData<AuthSession> sessionLiveData = new MutableLiveData<>(null);

    public AuthRepository(AuthSource authSource, UserDao userDao, TicketDao ticketDao,
                          PendingActionDao pendingActionDao, ExecutorProvider executors) {
        this.authSource = authSource;
        this.userDao = userDao;
        this.ticketDao = ticketDao;
        this.pendingActionDao = pendingActionDao;
        this.executors = executors;
    }

    public boolean isFirebaseConfigured() {
        return authSource.isAvailable();
    }

    public LiveData<AuthSession> observeSession() {
        return sessionLiveData;
    }

    public void restoreSession(AuthSource.Callback<AuthSession> callback) {
        authSource.loadCurrentSession(false, result -> {
            if (result.isSuccess()) {
                sessionLiveData.postValue(result.data);
                if (result.data != null) {
                    cacheUserRow(result.data, null);
                }
            }
            callback.onComplete(result);
        });
    }

    public void signIn(String email, String password, AuthSource.Callback<AuthSession> callback) {
        authSource.signIn(email, password, result -> {
            if (result.isSuccess() && result.data != null) {
                sessionLiveData.postValue(result.data);
                cacheUserRow(result.data, null);
            }
            callback.onComplete(result);
        });
    }

    public void register(String email, String password, String displayName, String phone,
                         AuthSource.Callback<AuthSession> callback) {
        authSource.register(email, password, displayName, phone, result -> {
            if (result.isSuccess() && result.data != null) {
                sessionLiveData.postValue(result.data);
                cacheUserRow(result.data, phone);
            }
            callback.onComplete(result);
        });
    }

    public void signOut() {
        String currentUid = authSource.getCurrentUid();
        authSource.signOut();
        sessionLiveData.postValue(null);
        executors.db().execute(() -> {
            if (currentUid != null) {
                ticketDao.clearTicketsForUser(currentUid);
            }
            pendingActionDao.clearAll();
            userDao.clearAllUsers();
        });
    }

    private void cacheUserRow(AuthSession session, String phone) {
        executors.db().execute(() -> {
            UserEntity existing = userDao.getUserSync(session.getUid());
            String resolvedPhone = phone != null ? phone : (existing != null ? existing.phone : "");
            String photo = existing != null ? existing.photoBase64 : null;
            String prefs = existing != null ? existing.preferencesJson : "{}";
            userDao.upsertUser(new UserEntity(
                    session.getUid(),
                    session.getDisplayName(),
                    session.getEmail(),
                    resolvedPhone,
                    photo,
                    prefs,
                    System.currentTimeMillis()
            ));
        });
    }
}
