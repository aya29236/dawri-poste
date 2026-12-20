package tn.dawri.poste.ui.admin;

import android.graphics.Bitmap;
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
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.gson.JsonObject;

import tn.dawri.poste.DawriPosteApp;
import tn.dawri.poste.R;
import tn.dawri.poste.core.AppContainer;
import tn.dawri.poste.core.AppViewModelFactory;
import tn.dawri.poste.core.QrUtils;
import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.data.local.entity.BranchEntity;
import tn.dawri.poste.databinding.DialogBranchQrBinding;
import tn.dawri.poste.databinding.FragmentAdminBranchesBinding;

public class AdminBranchesFragment extends Fragment {
    private FragmentAdminBranchesBinding binding;
    private AdminBranchesViewModel viewModel;
    private AdminBranchAdapter adapter;
    @Nullable
    private DialogBranchQrBinding activeQrBinding;
    @Nullable
    private BranchEntity activeQrBranch;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentAdminBranchesBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        WindowInsetsHelper.applyTopInsetPadding(binding.adminHero);

        AppContainer container = ((DawriPosteApp) requireActivity().getApplication()).getContainer();
        viewModel = new ViewModelProvider(this, new AppViewModelFactory(container))
                .get(AdminBranchesViewModel.class);

        adapter = new AdminBranchAdapter(new AdminBranchAdapter.Listener() {
            @Override
            public void onEdit(BranchEntity branch) {
                Bundle args = new Bundle();
                args.putString("branchId", branch.branchId);
                args.putString("name", branch.name);
                args.putString("address", branch.address);
                args.putString("phone", branch.phone);
                args.putDouble("lat", branch.lat);
                args.putDouble("lng", branch.lng);
                args.putInt("radius", branch.checkInRadiusMeters);
                NavHostFragment.findNavController(AdminBranchesFragment.this)
                        .navigate(R.id.action_admin_branches_to_editor, args);
            }

            @Override
            public void onViewQr(BranchEntity branch) {
                showQrDialog(branch);
            }
        });

        binding.rvAdminBranches.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvAdminBranches.setAdapter(adapter);

        binding.fabAddBranch.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.action_admin_branches_to_editor));

        viewModel.observeBranches().observe(getViewLifecycleOwner(), adapter::submitList);
        viewModel.observeQrResult().observe(getViewLifecycleOwner(), res -> {
            if (activeQrBinding == null || activeQrBranch == null || res == null) {
                return;
            }
            if (res.isSuccess() && res.data != null) {
                JsonObject obj = res.data;
                int version = obj.has("version") ? obj.get("version").getAsInt() : 1;
                String payload = obj.has("qrPayload") ? obj.get("qrPayload").getAsString() : "";
                renderQr(activeQrBinding, version, payload, false);
            } else {
                String fallback = "DAWRI:v1:" + activeQrBranch.branchId + ":PREVIEW-ONLY";
                renderQr(activeQrBinding, 1, fallback, true);
                Toast.makeText(requireContext(), R.string.qr_deploy_notice, Toast.LENGTH_SHORT).show();
            }
        });

        viewModel.refreshBranches();
    }

    private void showQrDialog(BranchEntity branch) {
        activeQrBranch = branch;
        activeQrBinding = DialogBranchQrBinding.inflate(getLayoutInflater());
        activeQrBinding.tvQrBranchName.setText(branch.name);
        renderQr(activeQrBinding, 1, "DAWRI:v1:" + branch.branchId + ":LOADING", false);

        activeQrBinding.btnRotateQr.setOnClickListener(v -> viewModel.loadOrRotateQr(branch.branchId, true));

        new AlertDialog.Builder(requireContext())
                .setView(activeQrBinding.getRoot())
                .setPositiveButton(android.R.string.ok, null)
                .setOnDismissListener(d -> {
                    activeQrBinding = null;
                    activeQrBranch = null;
                })
                .show();

        viewModel.loadOrRotateQr(branch.branchId, false);
    }

    private void renderQr(DialogBranchQrBinding qrB, int version, String payload, boolean isLocalPreview) {
        qrB.tvQrVersion.setText(getString(R.string.qr_version_fmt, version));
        qrB.tvQrPayload.setText(payload);
        qrB.tvQrNotice.setVisibility(isLocalPreview ? View.VISIBLE : View.GONE);
        if (isLocalPreview) {
            qrB.tvQrNotice.setText(R.string.qr_deploy_notice);
        }
        Bitmap bitmap = QrUtils.generateQrBitmap(payload, 512);
        if (bitmap != null) {
            qrB.ivQrBitmap.setImageBitmap(bitmap);
        }
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
