package tn.dawri.poste.ui.admin;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.google.gson.JsonObject;

import java.util.List;

import tn.dawri.poste.core.AppResult;
import tn.dawri.poste.core.ExecutorProvider;
import tn.dawri.poste.data.local.entity.BranchEntity;
import tn.dawri.poste.data.remote.PostalLookupSource;
import tn.dawri.poste.data.repository.BranchRepository;

public class AdminBranchesViewModel extends ViewModel {
    private final BranchRepository branchRepository;
    private final PostalLookupSource postalLookupSource;
    private final ExecutorProvider executors;

    private final MutableLiveData<AppResult<List<PostalLookupSource.PostalMatch>>> postalResults = new MutableLiveData<>();
    private final MutableLiveData<AppResult<JsonObject>> saveResult = new MutableLiveData<>();
    private final MutableLiveData<AppResult<JsonObject>> qrResult = new MutableLiveData<>();

    public AdminBranchesViewModel(BranchRepository branchRepository,
                                  PostalLookupSource postalLookupSource,
                                  ExecutorProvider executors) {
        this.branchRepository = branchRepository;
        this.postalLookupSource = postalLookupSource;
        this.executors = executors;
    }

    public LiveData<List<BranchEntity>> observeBranches() {
        return branchRepository.observeBranches();
    }

    public LiveData<AppResult<List<PostalLookupSource.PostalMatch>>> observePostalResults() {
        return postalResults;
    }

    public LiveData<AppResult<JsonObject>> observeSaveResult() {
        return saveResult;
    }

    public LiveData<AppResult<JsonObject>> observeQrResult() {
        return qrResult;
    }

    public void refreshBranches() {
        branchRepository.refreshBranches(null, null, () -> {});
    }

    public void lookupPostalCode(String query) {
        executors.io().execute(() -> postalResults.postValue(postalLookupSource.lookup(query)));
    }

    public void saveBranch(String branchId, String name, String address, double lat, double lng,
                           String phone, int radiusMeters, boolean active, boolean isUpdate) {
        executors.io().execute(() -> saveResult.postValue(
                branchRepository.saveBranchViaAdminApi(branchId, name, address, lat, lng, phone, radiusMeters, active, isUpdate)
        ));
    }

    public void loadOrRotateQr(String branchId, boolean rotate) {
        executors.io().execute(() -> qrResult.postValue(branchRepository.getOrRotateBranchQr(branchId, rotate)));
    }
}
