package tn.dawri.poste.ui.agent;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.google.firebase.firestore.ListenerRegistration;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

import tn.dawri.poste.core.AppResult;
import tn.dawri.poste.core.DateTimeUtils;
import tn.dawri.poste.core.ExecutorProvider;
import tn.dawri.poste.data.local.entity.ServiceEntity;
import tn.dawri.poste.data.repository.AgentRepository;
import tn.dawri.poste.data.repository.BranchRepository;
import tn.dawri.poste.domain.model.SanitizedQueueEntry;
import tn.dawri.poste.domain.model.ServiceStatus;

public class AgentViewModel extends ViewModel {
    private final AgentRepository agentRepository;
    private final BranchRepository branchRepository;
    private final ExecutorProvider executors;

    private final MutableLiveData<List<SanitizedQueueEntry>> queueEntries = new MutableLiveData<>(new ArrayList<>());
    private final MutableLiveData<AppResult<JsonObject>> actionResult = new MutableLiveData<>();
    private final MutableLiveData<String> selectedCounter = new MutableLiveData<>("Counter 1");
    private final MutableLiveData<String> selectedServiceId = new MutableLiveData<>("");
    private final MutableLiveData<Boolean> busy = new MutableLiveData<>(false);

    @Nullable
    private ListenerRegistration queueListener;
    private String listeningQueueId = "";

    public AgentViewModel(AgentRepository agentRepository, BranchRepository branchRepository, ExecutorProvider executors) {
        this.agentRepository = agentRepository;
        this.branchRepository = branchRepository;
        this.executors = executors;
    }

    public LiveData<List<ServiceEntity>> observeServices(String branchId) {
        return branchRepository.observeServices(branchId);
    }

    public ListenerRegistration syncServices(String branchId) {
        return branchRepository.syncBranchServices(branchId);
    }

    public LiveData<List<SanitizedQueueEntry>> observeQueueEntries() { return queueEntries; }
    public LiveData<AppResult<JsonObject>> observeActionResult() { return actionResult; }
    public LiveData<String> observeSelectedCounter() { return selectedCounter; }
    public LiveData<String> observeSelectedServiceId() { return selectedServiceId; }
    public LiveData<Boolean> observeBusy() { return busy; }

    public void clearActionResult() { actionResult.setValue(null); }
    public void selectCounter(String counter) { selectedCounter.setValue(counter); }

    public void selectService(String branchId, String serviceId) {
        selectedServiceId.setValue(serviceId);
        String queueId = branchId + "_" + serviceId + "_" + DateTimeUtils.formatDateKey(System.currentTimeMillis());
        if (queueId.equals(listeningQueueId)) {
            return;
        }
        detachQueueListener();
        listeningQueueId = queueId;
        queueListener = agentRepository.listenSanitizedQueue(queueId, queueEntries::postValue);
    }

    public String getActiveQueueId() { return listeningQueueId; }

    public void tickActiveQueue() {
        if (!listeningQueueId.isEmpty()) {
            executors.io().execute(() -> agentRepository.tickQueue(listeningQueueId));
        }
    }

    public void callNext(String branchId) {
        String svc = selectedServiceId.getValue();
        if (svc == null || svc.isEmpty()) return;
        String counter = selectedCounter.getValue() != null ? selectedCounter.getValue() : "Counter 1";
        runAsync(() -> agentRepository.callNext(branchId, svc, counter));
    }

    public void startService(String branchId, String ticketId) {
        runAsync(() -> agentRepository.startService(branchId, ticketId));
    }

    public void complete(String branchId, String ticketId, String outcome, @Nullable String reason) {
        runAsync(() -> agentRepository.completeService(branchId, ticketId, outcome, reason));
    }

    public void markAbsent(String branchId, String ticketId) {
        runAsync(() -> agentRepository.markAbsent(branchId, ticketId));
    }

    public void publishStatus(String branchId, String serviceId, ServiceStatus status, List<ServiceStatus> slots) {
        runAsync(() -> agentRepository.publishServiceStatus(branchId, serviceId, status, slots));
    }

    public void reportIncident(String branchId, @Nullable String serviceId, String severity, String message) {
        runAsync(() -> agentRepository.reportIncident(branchId, serviceId, severity, message));
    }

    private interface ApiCall {
        AppResult<JsonObject> execute();
    }

    private void runAsync(ApiCall call) {
        busy.setValue(true);
        executors.io().execute(() -> {
            AppResult<JsonObject> res = call.execute();
            busy.postValue(false);
            actionResult.postValue(res);
        });
    }

    public void detachQueueListener() {
        if (queueListener != null) {
            queueListener.remove();
            queueListener = null;
        }
        listeningQueueId = "";
    }

    @Override
    protected void onCleared() {
        detachQueueListener();
        super.onCleared();
    }
}
