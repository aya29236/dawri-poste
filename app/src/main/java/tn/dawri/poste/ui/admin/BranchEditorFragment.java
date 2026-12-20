package tn.dawri.poste.ui.admin;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import java.util.List;

import tn.dawri.poste.DawriPosteApp;
import tn.dawri.poste.R;
import tn.dawri.poste.core.AppContainer;
import tn.dawri.poste.core.AppViewModelFactory;
import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.data.remote.PostalLookupSource;
import tn.dawri.poste.databinding.FragmentAdminBranchEditorBinding;
import tn.dawri.poste.ui.common.map.MapViewController;
import tn.dawri.poste.ui.common.map.OsmMapViewController;

public class BranchEditorFragment extends Fragment {
    private FragmentAdminBranchEditorBinding binding;
    private AdminBranchesViewModel viewModel;
    private MapViewController mapController;

    private String editingBranchId = "";
    private double pickedLat = 36.8002;
    private double pickedLng = 10.1815;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentAdminBranchEditorBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        WindowInsetsHelper.applyTopInsetPadding(binding.editorHero);

        AppContainer container = ((DawriPosteApp) requireActivity().getApplication()).getContainer();
        viewModel = new ViewModelProvider(this, new AppViewModelFactory(container))
                .get(AdminBranchesViewModel.class);

        Bundle args = getArguments();
        if (args != null && args.containsKey("branchId")) {
            editingBranchId = args.getString("branchId", "");
            pickedLat = args.getDouble("lat", pickedLat);
            pickedLng = args.getDouble("lng", pickedLng);
            binding.tvEditorTitle.setText(R.string.admin_edit_branch);
            binding.etName.setText(args.getString("name", ""));
            binding.etAddress.setText(args.getString("address", ""));
            binding.etPhone.setText(args.getString("phone", ""));
            binding.etRadius.setText(String.valueOf(args.getInt("radius", 120)));
        }

        mapController = new OsmMapViewController();
        mapController.attach(binding.osmPickerMap);
        mapController.enablePinPicker(pickedLat, pickedLng, (lat, lng) -> {
            pickedLat = lat;
            pickedLng = lng;
            updateCoordsLabel();
        });
        updateCoordsLabel();

        binding.btnBack.setOnClickListener(v -> NavHostFragment.findNavController(this).popBackStack());

        binding.btnPostalLookup.setOnClickListener(v -> {
            String q = binding.etPostalQuery.getText() != null ? binding.etPostalQuery.getText().toString() : "";
            viewModel.lookupPostalCode(q);
        });

        binding.btnSaveBranch.setOnClickListener(v -> submitBranch());

        viewModel.observePostalResults().observe(getViewLifecycleOwner(), res -> {
            if (res == null) {
                return;
            }
            if (!res.isSuccess() || res.data == null || res.data.isEmpty()) {
                Toast.makeText(requireContext(), R.string.postal_no_results, Toast.LENGTH_SHORT).show();
                return;
            }
            showPostalMatchesDialog(res.data);
        });

        viewModel.observeSaveResult().observe(getViewLifecycleOwner(), res -> {
            if (res == null) {
                return;
            }
            if (res.isSuccess()) {
                Toast.makeText(requireContext(), "Branch saved and audit logged!", Toast.LENGTH_SHORT).show();
                NavHostFragment.findNavController(this).popBackStack();
            } else {
                Toast.makeText(
                        requireContext(),
                        res.errorMessage != null ? res.errorMessage : getString(R.string.qr_deploy_notice),
                        Toast.LENGTH_LONG
                ).show();
            }
        });
    }

    private void showPostalMatchesDialog(List<PostalLookupSource.PostalMatch> matches) {
        String[] labels = new String[matches.size()];
        for (int i = 0; i < matches.size(); i++) {
            labels[i] = matches.get(i).displayLabel();
        }
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.postal_lookup_btn)
                .setItems(labels, (dialog, which) -> {
                    PostalLookupSource.PostalMatch m = matches.get(which);
                    pickedLat = m.lat;
                    pickedLng = m.lng;
                    binding.etAddress.setText(m.locality + ", " + m.postalCode + " " + m.governorate);
                    binding.tvApproxWarning.setVisibility(View.VISIBLE);
                    mapController.setPickedPin(pickedLat, pickedLng);
                    mapController.centerOn(pickedLat, pickedLng, 14.5);
                    updateCoordsLabel();
                })
                .show();
    }

    private void submitBranch() {
        String name = binding.etName.getText() != null ? binding.etName.getText().toString().trim() : "";
        String address = binding.etAddress.getText() != null ? binding.etAddress.getText().toString().trim() : "";
        String phone = binding.etPhone.getText() != null ? binding.etPhone.getText().toString().trim() : "";
        String radiusStr = binding.etRadius.getText() != null ? binding.etRadius.getText().toString().trim() : "120";
        if (name.isEmpty() || address.isEmpty()) {
            Toast.makeText(requireContext(), R.string.err_empty_fields, Toast.LENGTH_SHORT).show();
            return;
        }
        int radius = 120;
        try {
            radius = Math.max(20, Math.min(1000, Integer.parseInt(radiusStr)));
        } catch (NumberFormatException ignored) {
            radius = 120;
        }
        viewModel.saveBranch(
                editingBranchId, name, address, pickedLat, pickedLng, phone, radius, true, !editingBranchId.isEmpty()
        );
    }

    private void updateCoordsLabel() {
        binding.tvPinCoords.setText(getString(R.string.branch_coords_fmt, pickedLat, pickedLng));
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
        binding = null;
        super.onDestroyView();
    }
}
