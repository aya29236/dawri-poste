package tn.dawri.poste.ui.customer;

import android.location.Location;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.google.gson.JsonObject;

import java.util.List;
import java.util.Locale;

import tn.dawri.poste.core.AppResult;
import tn.dawri.poste.core.ExecutorProvider;
import tn.dawri.poste.data.local.entity.TicketEntity;
import tn.dawri.poste.data.remote.AuthSource;
import tn.dawri.poste.data.remote.LocationSource;
import tn.dawri.poste.data.repository.TicketRepository;
import tn.dawri.poste.domain.model.TicketStatus;

public class TicketViewModel extends ViewModel {
    public enum TimerMode {
        NONE,
        ESTIMATED_WAIT,
        EXTENSION_HOLD,
        CHECKIN_DEADLINE,
        RECALL_DEADLINE
    }

    public static final class TimerSpec {
        public final TimerMode mode;
        public final long remainingMs;

        public TimerSpec(TimerMode mode, long remainingMs) {
            this.mode = mode;
            this.remainingMs = Math.max(0L, remainingMs);
        }
    }

    private final TicketRepository ticketRepository;
    private final AuthSource authSource;
    private final LocationSource locationSource;
    private final ExecutorProvider executors;

    private final MutableLiveData<AppResult<JsonObject>> joinResult = new MutableLiveData<>();
    private final MutableLiveData<AppResult<JsonObject>> actionResult = new MutableLiveData<>();
    private final MutableLiveData<Boolean> busy = new MutableLiveData<>(false);

    public TicketViewModel(TicketRepository ticketRepository, AuthSource authSource,
                           LocationSource locationSource, ExecutorProvider executors) {
        this.ticketRepository = ticketRepository;
        this.authSource = authSource;
        this.locationSource = locationSource;
        this.executors = executors;
    }

    public TicketRepository getTicketRepository() { return ticketRepository; }
    public LocationSource getLocationSource() { return locationSource; }
    public AuthSource getAuthSource() { return authSource; }

    @Nullable
    public LiveData<List<TicketEntity>> observeActiveTickets() {
        String uid = authSource.getCurrentUid();
        return uid != null ? ticketRepository.observeActiveTickets(uid) : null;
    }

    public LiveData<AppResult<JsonObject>> observeJoinResult() { return joinResult; }
    public LiveData<AppResult<JsonObject>> observeActionResult() { return actionResult; }
    public LiveData<Boolean> observeBusy() { return busy; }

    public void clearActionResult() { actionResult.setValue(null); }
    public void clearJoinResult() { joinResult.setValue(null); }

    public void join(String branchId, String serviceId, String idempotencyKey) {
        busy.setValue(true);
        if (locationSource.hasLocationPermission()) {
            locationSource.fetchBestLocation(loc -> executeJoin(branchId, serviceId, loc, idempotencyKey));
        } else {
            executeJoin(branchId, serviceId, null, idempotencyKey);
        }
    }

    private void executeJoin(String branchId, String serviceId, @Nullable Location loc, String key) {
        executors.io().execute(() -> {
            AppResult<JsonObject> res = ticketRepository.joinTicket(branchId, serviceId, loc, key);
            busy.postValue(false);
            joinResult.postValue(res);
        });
    }

    public void checkIn(String ticketId, String qrPayload, Location location) {
        busy.setValue(true);
        executors.io().execute(() -> {
            AppResult<JsonObject> res = ticketRepository.checkIn(ticketId, qrPayload, location);
            busy.postValue(false);
            actionResult.postValue(res);
        });
    }

    public void extend(String ticketId, int minutes) {
        busy.setValue(true);
        executors.io().execute(() -> {
            AppResult<JsonObject> res = ticketRepository.extend(ticketId, minutes);
            busy.postValue(false);
            actionResult.postValue(res);
        });
    }

    public void cancel(String ticketId) {
        busy.setValue(true);
        executors.io().execute(() -> {
            AppResult<JsonObject> res = ticketRepository.cancel(ticketId);
            busy.postValue(false);
            actionResult.postValue(res);
        });
    }

    /**
     * Pure ProgressBar formula clamped strictly to [0, 100]:
     * - Returns 100 if nobody was ahead at join/extension baseline.
     * - Never drops below 0 even if a closer same-window or returning INTERRUPTED ticket moves ahead.
     */
    public static int computeProgressPercent(int baselineAhead, int peopleAheadNow) {
        if (baselineAhead <= 0) {
            return 100;
        }
        int pct = Math.round(((baselineAhead - peopleAheadNow) * 100.0f) / baselineAhead);
        return Math.max(0, Math.min(100, pct));
    }

    /**
     * Dual-mode timer selector:
     * - CALLED with recallDeadlineAtMs -> RECALL_DEADLINE
     * - ARRIVAL_REQUIRED with checkInDeadlineAtMs -> CHECKIN_DEADLINE
     * - WAITING -> ESTIMATED_WAIT
     */
    public static TimerSpec computeTimerSpec(TicketEntity ticket, long nowMs) {
        if (ticket == null) {
            return new TimerSpec(TimerMode.NONE, 0L);
        }
        if (ticket.status == TicketStatus.CALLED && ticket.recallDeadlineAtMs > 0) {
            return new TimerSpec(TimerMode.RECALL_DEADLINE, ticket.recallDeadlineAtMs - nowMs);
        }
        if (ticket.status == TicketStatus.ARRIVAL_REQUIRED) {
            long effectiveDeadline = Math.max(ticket.checkInDeadlineAtMs, ticket.extensionUntilMs);
            if (effectiveDeadline > 0) {
                return new TimerSpec(TimerMode.CHECKIN_DEADLINE, effectiveDeadline - nowMs);
            }
        }
        if (ticket.status == TicketStatus.WAITING) {
            if (ticket.extensionUntilMs > nowMs) {
                return new TimerSpec(TimerMode.EXTENSION_HOLD, ticket.extensionUntilMs - nowMs);
            }
            return new TimerSpec(TimerMode.ESTIMATED_WAIT, ticket.estimatedWaitSeconds * 1000L);
        }
        return new TimerSpec(TimerMode.NONE, 0L);
    }

    /**
     * Never returns negative time. Returns mm:ss format.
     */
    public static String formatCountdownMmSs(long remainingMs) {
        long clampedSec = Math.max(0L, remainingMs / 1000L);
        long min = clampedSec / 60L;
        long sec = clampedSec % 60L;
        return String.format(Locale.US, "%02d:%02d", min, sec);
    }
}
