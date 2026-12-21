package tn.dawri.poste.ui.customer;

import android.Manifest;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.firebase.firestore.ListenerRegistration;

import tn.dawri.poste.DawriPosteApp;
import tn.dawri.poste.R;
import tn.dawri.poste.core.AppContainer;
import tn.dawri.poste.core.AppViewModelFactory;
import tn.dawri.poste.core.DateTimeUtils;
import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.databinding.FragmentCustomerHomeBinding;
import tn.dawri.poste.domain.model.BranchDisplayItem;
import tn.dawri.poste.ui.common.map.MapViewController;
import tn.dawri.poste.ui.common.map.OsmMapViewController;

/**
 * Split-screen Customer Home: OSMDroid OpenStreetMap on top + draggable rounded branch cards sheet below.
 */
public class CustomerHomeFragment extends Fragment {
    private FragmentCustomerHomeBinding binding;
    private CustomerHomeViewModel viewModel;
    private BranchCardAdapter adapter;
    private MapViewController mapController;
    private ActivityResultLauncher<String[]> locationPermissionLauncher;
    @Nullable
    private ListenerRegistration favoritesListener;

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        locationPermissionLauncher = registerForActivityResult(
                new ActivityResultContracts.RequestMultiplePermissions(),
                result -> {
                    boolean granted = Boolean.TRUE.equals(result.get(Manifest.permission.ACCESS_FINE_LOCATION))
                            || Boolean.TRUE.equals(result.get(Manifest.permission.ACCESS_COARSE_LOCATION));
                    if (binding != null) {
                        binding.tvLocationHint.setVisibility(granted ? View.GONE : View.VISIBLE);
                    }
                    if (viewModel != null) {
                        viewModel.requestLocationAndRefresh();
                    }
                }
        );
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentCustomerHomeBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        WindowInsetsHelper.applyTopInsetPadding(binding.homeOverlayTop);

        AppContainer container = ((DawriPosteApp) requireActivity().getApplication()).getContainer();
        viewModel = new ViewModelProvider(this, new AppViewModelFactory(container))
                .get(CustomerHomeViewModel.class);

        mapController = new OsmMapViewController();
        mapController.attach(binding.osmMap);

        adapter = new BranchCardAdapter(new BranchCardAdapter.Listener() {
            @Override
            public void onBranchClick(BranchDisplayItem item) {
                openBranchDetail(item.branch.branchId);
            }

            @Override
            public void onFavoriteToggle(BranchDisplayItem item) {
                viewModel.toggleFavorite(item.branch.branchId, !item.favorite);
            }
        });
        binding.rvBranches.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvBranches.setAdapter(adapter);

        BottomSheetBehavior<View> behavior = BottomSheetBehavior.from(binding.branchesSheet);
        behavior.setState(BottomSheetBehavior.STATE_COLLAPSED);

        String uid = container.authSource().getCurrentUid();
        if (uid != null) {
            favoritesListener = container.branchRepository().syncFavorites(uid);
        }

        setupSearchAndFilters();

        binding.swipeRefresh.setOnRefreshListener(() -> viewModel.requestLocationAndRefresh());
        binding.btnMyLocation.setOnClickListener(v -> {
            if (container.locationSource().hasLocationPermission()) {
                viewModel.requestLocationAndRefresh();
            } else {
                locationPermissionLauncher.launch(new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                });
            }
        });

        viewModel.observeItems().observe(getViewLifecycleOwner(), items -> {
            adapter.submitList(items);
            binding.tvEmptyState.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
            mapController.showBranches(items, item -> {
                mapController.centerOn(item.branch.lat, item.branch.lng, 14.5);
                openBranchDetail(item.branch.branchId);
            });
        });

        viewModel.observeUserLocation().observe(getViewLifecycleOwner(), loc -> {
            if (loc != null) {
                mapController.showUserLocation(loc.getLatitude(), loc.getLongitude());
                mapController.centerOn(loc.getLatitude(), loc.getLongitude(), 12.8);
            }
        });

        viewModel.observeRefreshing().observe(getViewLifecycleOwner(), refreshing ->
                binding.swipeRefresh.setRefreshing(Boolean.TRUE.equals(refreshing)));

        viewModel.observeLastSyncedAt().observe(getViewLifecycleOwner(), ts -> {
            if (ts != null && ts > 0 && !container.branchFirestoreSource().isAvailable()) {
                binding.tvOfflineBanner.setVisibility(View.VISIBLE);
                binding.tvOfflineBanner.setText(getString(R.string.offline_banner, DateTimeUtils.formatTimeHHmm(ts)));
            } else {
                binding.tvOfflineBanner.setVisibility(View.GONE);
            }
        });

        if (container.locationSource().hasLocationPermission()) {
            binding.tvLocationHint.setVisibility(View.GONE);
            viewModel.requestLocationAndRefresh();
        } else {
            binding.tvLocationHint.setVisibility(View.VISIBLE);
            viewModel.refreshAll();
        }
    }

    private void setupSearchAndFilters() {
        binding.etSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                viewModel.setSearchQuery(s != null ? s.toString() : "");
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        binding.chipSortFastest.setOnClickListener(v -> selectSort(CustomerHomeViewModel.SortMode.SAVES_MOST_TIME));
        binding.chipSortDistance.setOnClickListener(v -> selectSort(CustomerHomeViewModel.SortMode.DISTANCE));
        binding.chipSortWait.setOnClickListener(v -> selectSort(CustomerHomeViewModel.SortMode.WAIT_TIME));
        binding.chipFilterAvailable.setOnCheckedChangeListener((btn, checked) -> viewModel.setAvailableOnly(checked));
        binding.chipFilterFavorites.setOnCheckedChangeListener((btn, checked) -> viewModel.setFavoritesOnly(checked));
    }

    private void selectSort(CustomerHomeViewModel.SortMode mode) {
        binding.chipSortFastest.setChecked(mode == CustomerHomeViewModel.SortMode.SAVES_MOST_TIME);
        binding.chipSortDistance.setChecked(mode == CustomerHomeViewModel.SortMode.DISTANCE);
        binding.chipSortWait.setChecked(mode == CustomerHomeViewModel.SortMode.WAIT_TIME);
        viewModel.setSortMode(mode);
    }

    private void openBranchDetail(String branchId) {
        Bundle args = new Bundle();
        args.putString("branchId", branchId);
        NavHostFragment.findNavController(this).navigate(R.id.action_home_to_branch_detail, args);
    }

    @Override
    public void onResume() {
        super.onResume();
        if (mapController != null) {
            mapController.onResume();
        }
    }

    @Override
    public void onPause() {
        if (mapController != null) {
            mapController.onPause();
        }
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        if (favoritesListener != null) {
            favoritesListener.remove();
            favoritesListener = null;
        }
        binding = null;
        super.onDestroyView();
    }
}
