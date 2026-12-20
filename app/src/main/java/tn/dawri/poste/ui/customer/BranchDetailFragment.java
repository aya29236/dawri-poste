package tn.dawri.poste.ui.customer;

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

import com.google.firebase.firestore.ListenerRegistration;

import java.util.UUID;

import tn.dawri.poste.DawriPosteApp;
import tn.dawri.poste.R;
import tn.dawri.poste.core.AppContainer;
import tn.dawri.poste.core.AppViewModelFactory;
import tn.dawri.poste.core.IntentUtils;
import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.data.local.entity.BranchEntity;
import tn.dawri.poste.data.local.entity.FavoriteEntity;
import tn.dawri.poste.databinding.FragmentBranchDetailBinding;

public class BranchDetailFragment extends Fragment {
    private FragmentBranchDetailBinding binding;
    private ServiceCardAdapter adapter;
    private TicketViewModel ticketViewModel;
    private BranchEntity currentBranch;
    private boolean isFavorite = false;
    private boolean isJoining = false;
    @Nullable
    private ListenerRegistration serviceListener;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentBranchDetailBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        WindowInsetsHelper.applyTopInsetPadding(binding.detailHero);

        String branchId = getArguments() != null ? getArguments().getString("branchId", "") : "";
        AppContainer container = ((DawriPosteApp) requireActivity().getApplication()).getContainer();
        ticketViewModel = new ViewModelProvider(this, new AppViewModelFactory(container))
                .get(TicketViewModel.class);
        String uid = container.authSource().getCurrentUid();

        adapter = new ServiceCardAdapter((service, effectiveStatus) -> {
            if (isJoining) {
                return;
            }
            isJoining = true;
            Toast.makeText(requireContext(), R.string.ticket_joining, Toast.LENGTH_SHORT).show();
            String requestId = UUID.randomUUID().toString();
            ticketViewModel.join(branchId, service.serviceId, requestId);
        });
        binding.rvServices.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvServices.setAdapter(adapter);

        ticketViewModel.observeJoinResult().observe(getViewLifecycleOwner(), res -> {
            if (res == null) return;
            isJoining = false;
            ticketViewModel.clearJoinResult();
            if (res.isSuccess()) {
                NavHostFragment.findNavController(this).navigate(R.id.action_detail_to_my_ticket);
            } else {
                new AlertDialog.Builder(requireContext())
                        .setTitle(res.errorCode != null ? res.errorCode : "UNABLE TO JOIN")
                        .setMessage(res.errorMessage != null ? res.errorMessage : "Could not join queue.")
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
            }
        });

        binding.btnBack.setOnClickListener(v -> NavHostFragment.findNavController(this).popBackStack());

        container.branchRepository().observeBranch(branchId).observe(getViewLifecycleOwner(), branch -> {
            if (branch == null) {
                return;
            }
            currentBranch = branch;
            binding.tvBranchName.setText(branch.name);
            binding.tvBranchAddress.setText(branch.address);
            binding.tvInterruptions.setText(getString(R.string.interruptions_30d_fmt, branch.interruptionCount30d));
        });

        container.branchRepository().observeServices(branchId).observe(getViewLifecycleOwner(), adapter::submitList);
        serviceListener = container.branchRepository().syncBranchServices(branchId);

        if (uid != null) {
            container.branchRepository().observeFavorites(uid).observe(getViewLifecycleOwner(), favs -> {
                isFavorite = false;
                if (favs != null) {
                    for (FavoriteEntity f : favs) {
                        if (branchId.equals(f.branchId)) {
                            isFavorite = true;
                            break;
                        }
                    }
                }
                binding.btnFavorite.setImageResource(isFavorite ? R.drawable.ic_favorite_filled : R.drawable.ic_favorite_border);
            });
            binding.btnFavorite.setOnClickListener(v ->
                    container.branchRepository().toggleFavorite(uid, branchId, !isFavorite));
        }

        binding.btnCall.setOnClickListener(v -> {
            if (currentBranch != null) {
                IntentUtils.dialPhone(requireContext(), currentBranch.phone);
            }
        });
        binding.btnSms.setOnClickListener(v -> {
            if (currentBranch != null) {
                IntentUtils.sendSms(
                        requireContext(),
                        currentBranch.phone,
                        getString(R.string.sms_inquiry_template, currentBranch.name)
                );
            }
        });
        binding.btnMap.setOnClickListener(v -> {
            if (currentBranch != null) {
                IntentUtils.openMap(requireContext(), currentBranch.lat, currentBranch.lng, currentBranch.name);
            }
        });
        binding.btnShare.setOnClickListener(v -> {
            if (currentBranch != null) {
                IntentUtils.shareText(
                        requireContext(),
                        currentBranch.name,
                        getString(R.string.share_branch_fmt, currentBranch.name, currentBranch.address)
                );
            }
        });
    }

    @Override
    public void onDestroyView() {
        if (serviceListener != null) {
            serviceListener.remove();
            serviceListener = null;
        }
        binding = null;
        super.onDestroyView();
    }
}
