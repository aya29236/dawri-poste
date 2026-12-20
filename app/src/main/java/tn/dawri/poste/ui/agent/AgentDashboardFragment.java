package tn.dawri.poste.ui.agent;

import android.os.Bundle;
import android.os.CountDownTimer;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.android.material.chip.Chip;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.List;

import tn.dawri.poste.DawriPosteApp;
import tn.dawri.poste.R;
import tn.dawri.poste.core.AppContainer;
import tn.dawri.poste.core.AppViewModelFactory;
import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.data.local.entity.ServiceEntity;
import tn.dawri.poste.databinding.DialogFailReasonBinding;
import tn.dawri.poste.databinding.DialogIncidentReportBinding;
import tn.dawri.poste.databinding.FragmentAgentDashboardBinding;
import tn.dawri.poste.domain.model.AuthSession;
import tn.dawri.poste.domain.model.SanitizedQueueEntry;
import tn.dawri.poste.domain.model.TicketStatus;
import tn.dawri.poste.ui.auth.AuthViewModel;
import tn.dawri.poste.ui.customer.TicketViewModel;

public class AgentDashboardFragment extends Fragment {
    private static final long HEARTBEAT_MS = 30_000L;

    private FragmentAgentDashboardBinding binding;
    private AgentViewModel viewModel;
    private SanitizedQueueAdapter adapter;
    private String branchId = "";
    @Nullable
    private SanitizedQueueEntry currentEntry;
    @Nullable
    private ListenerRegistration serviceListener;
    @Nullable
    private CountDownTimer recallTimer;

    private final Handler heartbeatHandler = new Handler(Looper.getMainLooper());
    private final Runnable heartbeatRunnable = new Runnable() {
        @Override
        public void run() {
            viewModel.tickActiveQueue();
            heartbeatHandler.postDelayed(this, HEARTBEAT_MS);
        }
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentAgentDashboardBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        WindowInsetsHelper.applyTopInsetPadding(binding.agentHero);

        AppContainer container = ((DawriPosteApp) requireActivity().getApplication()).getContainer();
        viewModel = new ViewModelProvider(this, new AppViewModelFactory(container)).get(AgentViewModel.class);
        AuthViewModel authVm = new ViewModelProvider(requireActivity()).get(AuthViewModel.class);
        AuthSession session = authVm.observeSession().getValue();
        branchId = (session != null && session.getBranchId() != null) ? session.getBranchId() : "";

        binding.tvAgentBranch.setText(branchId.isEmpty() ? getString(R.string.agent_branch_missing) : branchId);

        adapter = new SanitizedQueueAdapter();
        binding.rvAgentQueue.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvAgentQueue.setAdapter(adapter);

        setupCounterChips();
        setupButtons();

        if (!branchId.isEmpty()) {
            serviceListener = viewModel.syncServices(branchId);
            viewModel.observeServices(branchId).observe(getViewLifecycleOwner(), this::populateServiceChips);
        }

        viewModel.observeQueueEntries().observe(getViewLifecycleOwner(), entries -> {
            adapter.submitList(entries);
            binding.tvQueueEmpty.setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);
            updateCurrentEntryCard(entries);
        });

        viewModel.observeActionResult().observe(getViewLifecycleOwner(), res -> {
            if (res == null) return;
            viewModel.clearActionResult();
            if (res.isSuccess()) {
                Toast.makeText(requireContext(), "Done!", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(requireContext(),
                        res.errorMessage != null ? res.errorMessage : "Action failed.",
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    private void setupCounterChips() {
        binding.chipCounter1.setOnClickListener(v -> viewModel.selectCounter("Counter 1"));
        binding.chipCounter2.setOnClickListener(v -> viewModel.selectCounter("Counter 2"));
        binding.chipCounter3.setOnClickListener(v -> viewModel.selectCounter("Counter 3"));
        binding.chipCounter4.setOnClickListener(v -> viewModel.selectCounter("Counter 4"));
    }

    private void populateServiceChips(List<ServiceEntity> services) {
        if (services == null || services.isEmpty() || binding == null) return;
        binding.chipGroupServices.removeAllViews();
        String currentSvc = viewModel.observeSelectedServiceId().getValue();
        for (int i = 0; i < services.size(); i++) {
            ServiceEntity s = services.get(i);
            Chip chip = new Chip(requireContext());
            chip.setText(s.name);
            chip.setCheckable(true);
            boolean selected = (currentSvc == null || currentSvc.isEmpty()) ? i == 0 : s.serviceId.equals(currentSvc);
            chip.setChecked(selected);
            chip.setOnClickListener(v -> viewModel.selectService(branchId, s.serviceId));
            binding.chipGroupServices.addView(chip);
            if (selected) {
                viewModel.selectService(branchId, s.serviceId);
            }
        }
    }

    private void setupButtons() {
        binding.btnCallNext.setOnClickListener(v -> viewModel.callNext(branchId));
        binding.btnStart.setOnClickListener(v -> {
            if (currentEntry != null) viewModel.startService(branchId, currentEntry.ticketId);
        });
        binding.btnAbsent.setOnClickListener(v -> {
            if (currentEntry != null) viewModel.markAbsent(branchId, currentEntry.ticketId);
        });
        binding.btnComplete.setOnClickListener(v -> {
            if (currentEntry != null) viewModel.complete(branchId, currentEntry.ticketId, "COMPLETED", null);
        });
        binding.btnFail.setOnClickListener(v -> {
            if (currentEntry != null) showFailDialog(currentEntry);
        });
        binding.btnReportIncident.setOnClickListener(v -> showIncidentDialog());
    }

    private void updateCurrentEntryCard(List<SanitizedQueueEntry> entries) {
        cancelRecallTimer();
        SanitizedQueueEntry found = null;
        for (SanitizedQueueEntry e : entries) {
            if (e.status == TicketStatus.IN_SERVICE || e.status == TicketStatus.CALLED) {
                found = e;
                break;
            }
        }
        currentEntry = found;
        if (found == null) {
            binding.tvCurrentStatus.setText(R.string.agent_current_empty);
            binding.tvCurrentCode.setText("---");
            binding.tvRecallCountdown.setVisibility(View.GONE);
            binding.btnStart.setEnabled(false);
            binding.btnAbsent.setEnabled(false);
            binding.btnComplete.setEnabled(false);
            binding.btnFail.setEnabled(false);
            return;
        }
        binding.tvCurrentStatus.setText(found.status.name());
        binding.tvCurrentCode.setText(found.code);
        boolean isCalled = found.status == TicketStatus.CALLED;
        boolean isServing = found.status == TicketStatus.IN_SERVICE;
        binding.btnStart.setEnabled(isCalled);
        binding.btnAbsent.setEnabled(isCalled);
        binding.btnComplete.setEnabled(isServing);
        binding.btnFail.setEnabled(isServing);

        if (isCalled && found.recallDeadlineAtMs > 0) {
            long rem = found.recallDeadlineAtMs - System.currentTimeMillis();
            binding.tvRecallCountdown.setVisibility(View.VISIBLE);
            if (rem <= 0) {
                binding.tvRecallCountdown.setText("00:00");
            } else {
                recallTimer = new CountDownTimer(rem, 1000L) {
                    @Override public void onTick(long ms) {
                        if (binding != null) {
                            binding.tvRecallCountdown.setText("Recall: " + TicketViewModel.formatCountdownMmSs(ms));
                        }
                    }
                    @Override public void onFinish() {
                        if (binding != null) binding.tvRecallCountdown.setText("Recall expired — tap Absent");
                    }
                }.start();
            }
        } else {
            binding.tvRecallCountdown.setVisibility(View.GONE);
        }
    }

    private void showFailDialog(SanitizedQueueEntry entry) {
        DialogFailReasonBinding d = DialogFailReasonBinding.inflate(getLayoutInflater());
        d.chipReasonDoc.setOnClickListener(v -> d.etFailReason.setText(R.string.fail_chip_doc));
        d.chipReasonOutage.setOnClickListener(v -> d.etFailReason.setText(R.string.fail_chip_outage));
        d.chipReasonWrong.setOnClickListener(v -> d.etFailReason.setText(R.string.fail_chip_wrong));
        d.chipReasonOther.setOnClickListener(v -> d.etFailReason.setText(""));

        new AlertDialog.Builder(requireContext())
                .setView(d.getRoot())
                .setPositiveButton(R.string.agent_fail, (dialog, which) -> {
                    String reason = d.etFailReason.getText() != null ? d.etFailReason.getText().toString().trim() : "";
                    if (reason.length() < 3) {
                        Toast.makeText(requireContext(), "Failure reason is required.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    viewModel.complete(branchId, entry.ticketId, "FAILED", reason);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showIncidentDialog() {
        DialogIncidentReportBinding d = DialogIncidentReportBinding.inflate(getLayoutInflater());
        new AlertDialog.Builder(requireContext())
                .setView(d.getRoot())
                .setPositiveButton(R.string.agent_report_incident, (dialog, which) -> {
                    String sev = d.chipSevHigh.isChecked() ? "HIGH" : (d.chipSevLow.isChecked() ? "LOW" : "MEDIUM");
                    String msg = d.etIncidentMessage.getText() != null ? d.etIncidentMessage.getText().toString().trim() : "";
                    if (msg.length() < 5) {
                        Toast.makeText(requireContext(), "Please describe the incident (min 5 chars).", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    viewModel.reportIncident(branchId, viewModel.observeSelectedServiceId().getValue(), sev, msg);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void cancelRecallTimer() {
        if (recallTimer != null) {
            recallTimer.cancel();
            recallTimer = null;
        }
    }

    @Override
    public void onResume() {
        super.onResume();
        heartbeatHandler.removeCallbacks(heartbeatRunnable);
        heartbeatHandler.postDelayed(heartbeatRunnable, HEARTBEAT_MS);
    }

    @Override
    public void onPause() {
        heartbeatHandler.removeCallbacks(heartbeatRunnable);
        super.onPause();
    }

    @Override
    public void onDestroyView() {
        cancelRecallTimer();
        heartbeatHandler.removeCallbacks(heartbeatRunnable);
        if (serviceListener != null) {
            serviceListener.remove();
            serviceListener = null;
        }
        binding = null;
        super.onDestroyView();
    }
}
