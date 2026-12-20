package tn.dawri.poste.ui.customer;

import android.location.Location;

import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import tn.dawri.poste.core.DateTimeUtils;
import tn.dawri.poste.core.GeohashUtils;
import tn.dawri.poste.data.local.entity.BranchEntity;
import tn.dawri.poste.data.local.entity.FavoriteEntity;
import tn.dawri.poste.data.local.entity.ServiceEntity;
import tn.dawri.poste.data.remote.AuthSource;
import tn.dawri.poste.data.remote.LocationSource;
import tn.dawri.poste.data.repository.BranchRepository;
import tn.dawri.poste.domain.model.BranchDisplayItem;
import tn.dawri.poste.domain.model.ServiceStatus;

public class CustomerHomeViewModel extends ViewModel {
    public enum SortMode {
        SAVES_MOST_TIME,
        DISTANCE,
        WAIT_TIME
    }

    private final BranchRepository branchRepository;
    private final LocationSource locationSource;
    private final AuthSource authSource;

    private final MutableLiveData<String> searchQuery = new MutableLiveData<>("");
    private final MutableLiveData<Boolean> favoritesOnly = new MutableLiveData<>(false);
    private final MutableLiveData<Boolean> availableOnly = new MutableLiveData<>(false);
    private final MutableLiveData<SortMode> sortMode = new MutableLiveData<>(SortMode.SAVES_MOST_TIME);
    private final MutableLiveData<Location> userLocation = new MutableLiveData<>(null);
    private final MutableLiveData<Boolean> refreshing = new MutableLiveData<>(false);
    private final MediatorLiveData<List<BranchDisplayItem>> displayItems = new MediatorLiveData<>(new ArrayList<>());

    private List<BranchEntity> rawBranches = new ArrayList<>();
    private Set<String> favoriteIds = new HashSet<>();
    private final Map<String, List<ServiceEntity>> servicesByBranch = new HashMap<>();
    private final Set<String> observedServiceBranches = new HashSet<>();

    public CustomerHomeViewModel(BranchRepository branchRepository, LocationSource locationSource, AuthSource authSource) {
        this.branchRepository = branchRepository;
        this.locationSource = locationSource;
        this.authSource = authSource;

        displayItems.addSource(branchRepository.observeBranches(), branches -> {
            rawBranches = branches != null ? branches : new ArrayList<>();
            for (BranchEntity b : rawBranches) {
                if (observedServiceBranches.add(b.branchId)) {
                    displayItems.addSource(branchRepository.observeServices(b.branchId), svcs -> {
                        servicesByBranch.put(b.branchId, svcs != null ? svcs : new ArrayList<>());
                        recompute();
                    });
                }
            }
            recompute();
        });

        String uid = authSource.getCurrentUid();
        if (uid != null) {
            displayItems.addSource(branchRepository.observeFavorites(uid), favs -> {
                Set<String> set = new HashSet<>();
                if (favs != null) {
                    for (FavoriteEntity f : favs) {
                        set.add(f.branchId);
                    }
                }
                favoriteIds = set;
                recompute();
            });
        }

        displayItems.addSource(searchQuery, q -> recompute());
        displayItems.addSource(favoritesOnly, f -> recompute());
        displayItems.addSource(availableOnly, a -> recompute());
        displayItems.addSource(sortMode, s -> recompute());
        displayItems.addSource(userLocation, l -> recompute());
    }

    public LiveData<List<BranchDisplayItem>> observeItems() { return displayItems; }
    public LiveData<Location> observeUserLocation() { return userLocation; }
    public LiveData<Boolean> observeRefreshing() { return refreshing; }
    public LiveData<Long> observeLastSyncedAt() { return branchRepository.observeLastSyncedAt(); }
    public LiveData<SortMode> observeSortMode() { return sortMode; }

    public BranchRepository getBranchRepository() { return branchRepository; }

    public void setSearchQuery(String query) { searchQuery.setValue(query != null ? query : ""); }
    public void setFavoritesOnly(boolean value) { favoritesOnly.setValue(value); }
    public void setAvailableOnly(boolean value) { availableOnly.setValue(value); }
    public void setSortMode(SortMode mode) { sortMode.setValue(mode); }

    public void refreshAll() {
        refreshing.setValue(true);
        Location loc = userLocation.getValue();
        Double lat = loc != null ? loc.getLatitude() : null;
        Double lng = loc != null ? loc.getLongitude() : null;
        branchRepository.refreshBranches(lat, lng, () -> refreshing.postValue(false));
    }

    public void requestLocationAndRefresh() {
        if (locationSource.hasLocationPermission()) {
            locationSource.fetchBestLocation(loc -> {
                userLocation.postValue(loc);
                refreshAll();
            });
        } else {
            refreshAll();
        }
    }

    public void toggleFavorite(String branchId, boolean add) {
        String uid = authSource.getCurrentUid();
        if (uid == null) {
            return;
        }
        branchRepository.toggleFavorite(uid, branchId, add);
    }

    private void recompute() {
        long nowMs = System.currentTimeMillis();
        String query = searchQuery.getValue() != null ? searchQuery.getValue().trim().toLowerCase(Locale.US) : "";
        boolean favOnly = Boolean.TRUE.equals(favoritesOnly.getValue());
        boolean availOnly = Boolean.TRUE.equals(availableOnly.getValue());
        SortMode mode = sortMode.getValue() != null ? sortMode.getValue() : SortMode.SAVES_MOST_TIME;
        Location loc = userLocation.getValue();

        List<BranchDisplayItem> computed = new ArrayList<>();
        int bestGreenScore = Integer.MAX_VALUE;

        for (BranchEntity b : rawBranches) {
            boolean isFav = favoriteIds.contains(b.branchId);
            if (favOnly && !isFav) {
                continue;
            }
            if (!query.isEmpty()) {
                boolean matchesBranch = b.name.toLowerCase(Locale.US).contains(query)
                        || b.address.toLowerCase(Locale.US).contains(query);
                boolean matchesService = false;
                List<ServiceEntity> svcs = servicesByBranch.get(b.branchId);
                if (svcs != null) {
                    for (ServiceEntity s : svcs) {
                        if (s.name.toLowerCase(Locale.US).contains(query)) {
                            matchesService = true;
                            break;
                        }
                    }
                }
                if (!matchesBranch && !matchesService) {
                    continue;
                }
            }

            ServiceStatus status = aggregateEffectiveStatus(servicesByBranch.get(b.branchId), nowMs);
            if (availOnly && status != ServiceStatus.AVAILABLE) {
                continue;
            }
            long lastConfirmed = maxConfirmedAt(servicesByBranch.get(b.branchId));
            double distance = loc != null
                    ? GeohashUtils.haversineMeters(loc.getLatitude(), loc.getLongitude(), b.lat, b.lng)
                    : -1;
            int travelMin = distance >= 0 ? GeohashUtils.estimateTravelMinutes(distance, 20.0) : 20;
            int waitMin = estimateWaitMinutes(b.branchId, servicesByBranch.get(b.branchId));

            if (status == ServiceStatus.AVAILABLE) {
                int score = Math.max(travelMin, waitMin);
                if (score < bestGreenScore) {
                    bestGreenScore = score;
                }
            }
            computed.add(new BranchDisplayItem(b, status, distance, travelMin, waitMin, isFav, false, lastConfirmed));
        }

        List<BranchDisplayItem> tagged = new ArrayList<>(computed.size());
        for (BranchDisplayItem item : computed) {
            boolean fastest = item.effectiveStatus == ServiceStatus.AVAILABLE
                    && item.savesMostTimeScore == bestGreenScore
                    && bestGreenScore < Integer.MAX_VALUE;
            tagged.add(new BranchDisplayItem(
                    item.branch, item.effectiveStatus, item.distanceMeters,
                    item.travelMinutes, item.queueWaitMinutes, item.favorite, fastest, item.lastConfirmedAtMs
            ));
        }

        Comparator<BranchDisplayItem> cmp;
        if (mode == SortMode.DISTANCE) {
            cmp = (a, b) -> {
                double da = a.distanceMeters >= 0 ? a.distanceMeters : Double.MAX_VALUE;
                double db = b.distanceMeters >= 0 ? b.distanceMeters : Double.MAX_VALUE;
                return Double.compare(da, db);
            };
        } else if (mode == SortMode.WAIT_TIME) {
            cmp = Comparator.comparingInt(a -> a.queueWaitMinutes);
        } else {
            // "Saves most time" ranks AVAILABLE (green) branches first by max(travelTime, queueWait)
            cmp = (a, b) -> {
                int greenA = a.effectiveStatus == ServiceStatus.AVAILABLE ? 0 : 1;
                int greenB = b.effectiveStatus == ServiceStatus.AVAILABLE ? 0 : 1;
                if (greenA != greenB) {
                    return Integer.compare(greenA, greenB);
                }
                return Integer.compare(a.savesMostTimeScore, b.savesMostTimeScore);
            };
        }
        Collections.sort(tagged, cmp);
        displayItems.setValue(tagged);
    }

    private ServiceStatus aggregateEffectiveStatus(@Nullable List<ServiceEntity> svcs, long nowMs) {
        if (svcs == null || svcs.isEmpty()) {
            return ServiceStatus.UNCONFIRMED;
        }
        boolean hasLimited = false;
        boolean hasUnavailable = false;
        for (ServiceEntity s : svcs) {
            ServiceStatus eff = DateTimeUtils.computeEffectiveStatus(s.status, s.lastConfirmedAtMs, nowMs);
            if (eff == ServiceStatus.AVAILABLE) {
                return ServiceStatus.AVAILABLE;
            }
            if (eff == ServiceStatus.LIMITED) {
                hasLimited = true;
            } else if (eff == ServiceStatus.UNAVAILABLE) {
                hasUnavailable = true;
            }
        }
        if (hasLimited) {
            return ServiceStatus.LIMITED;
        }
        if (hasUnavailable) {
            return ServiceStatus.UNAVAILABLE;
        }
        return ServiceStatus.UNCONFIRMED;
    }

    private long maxConfirmedAt(@Nullable List<ServiceEntity> svcs) {
        long max = 0L;
        if (svcs != null) {
            for (ServiceEntity s : svcs) {
                if (s.lastConfirmedAtMs > max) {
                    max = s.lastConfirmedAtMs;
                }
            }
        }
        return max;
    }

    private int estimateWaitMinutes(String branchId, @Nullable List<ServiceEntity> svcs) {
        int base = 8;
        if (svcs != null && !svcs.isEmpty()) {
            ServiceEntity first = svcs.get(0);
            int avgMin = Math.max(1, first.avgDurationSeconds / 60);
            base = Math.max(2, (avgMin * 2) / Math.max(1, first.activeCounters));
        }
        // Deterministic variance across demo branches so sorting is visually demonstrable before queues fill
        int hashOffset = Math.abs(branchId.hashCode()) % 12;
        return base + hashOffset;
    }
}
