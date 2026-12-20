package tn.dawri.poste.ui.agent;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.firebase.firestore.ListenerRegistration;

import tn.dawri.poste.DawriPosteApp;
import tn.dawri.poste.core.AppContainer;
import tn.dawri.poste.core.AppViewModelFactory;
import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.databinding.FragmentAgentTimelineBinding;
import tn.dawri.poste.domain.model.AuthSession;
import tn.dawri.poste.ui.auth.AuthViewModel;

public class AgentTimelineFragment extends Fragment {
    private FragmentAgentTimelineBinding binding;
    private AgentViewModel viewModel;
    private AgentTimelineAdapter adapter;
    private String branchId = "";
    @Nullable
    private ListenerRegistration serviceListener;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentAgentTimelineBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        WindowInsetsHelper.applyTopInsetPadding(binding.timelineHero);

        AppContainer container = ((DawriPosteApp) requireActivity().getApplication()).getContainer();
        viewModel = new ViewModelProvider(this, new AppViewModelFactory(container)).get(AgentViewModel.class);
        AuthViewModel authVm = new ViewModelProvider(requireActivity()).get(AuthViewModel.class);
        AuthSession session = authVm.observeSession().getValue();
        branchId = (session != null && session.getBranchId() != null) ? session.getBranchId() : "";

        adapter = new AgentTimelineAdapter((service, primaryStatus, slots) ->
                viewModel.publishStatus(branchId, service.serviceId, primaryStatus, slots));
        binding.rvTimelines.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvTimelines.setAdapter(adapter);

        if (!branchId.isEmpty()) {
            serviceListener = viewModel.syncServices(branchId);
            viewModel.observeServices(branchId).observe(getViewLifecycleOwner(), adapter::submitList);
        }

        viewModel.observeActionResult().observe(getViewLifecycleOwner(), res -> {
            if (res == null) return;
            viewModel.clearActionResult();
            if (res.isSuccess()) {
                Toast.makeText(requireContext(), "Timeline published & confirmed!", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(requireContext(),
                        res.errorMessage != null ? res.errorMessage : "Publish failed.",
                        Toast.LENGTH_LONG).show();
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
