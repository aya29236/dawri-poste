package tn.dawri.poste.ui.customer;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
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
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import com.google.firebase.firestore.ListenerRegistration;

import java.util.List;

import tn.dawri.poste.DawriPosteApp;
import tn.dawri.poste.R;
import tn.dawri.poste.core.AppContainer;
import tn.dawri.poste.core.AppViewModelFactory;
import tn.dawri.poste.core.IntentUtils;
import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.data.local.entity.TicketEntity;
import tn.dawri.poste.databinding.DialogExtendTicketBinding;
import tn.dawri.poste.databinding.FragmentMyTicketBinding;
import tn.dawri.poste.domain.model.TicketStatus;

public class MyTicketFragment extends Fragment {
    private static final long HEARTBEAT_MS = 30_000L;

    private FragmentMyTicketBinding binding;
    private TicketViewModel viewModel;
    @Nullable
    private TicketEntity currentTicket;
    @Nullable
    private ListenerRegistration ticketsListener;
    @Nullable
    private ListenerRegistration queueListener;
    private String listeningQueueId = "";
    @Nullable
    private CountDownTimer activeTimer;
    @Nullable
    private ObjectAnimator pulseAnimator;

    private final Handler heartbeatHandler = new Handler(Looper.getMainLooper());
    private long lastFinishTickAtMs = 0L;
    private final Runnable heartbeatRunnable = new Runnable() {
        @Override
        public void run() {
            if (currentTicket != null && currentTicket.status.isActive()) {
                String queueId = currentTicket.branchId + "_" + currentTicket.serviceId + "_" + currentTicket.dateKey;
                viewModel.getTicketRepository().tickQueue(queueId);
                heartbeatHandler.postDelayed(this, HEARTBEAT_MS);
            }
        }
    };

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentMyTicketBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        WindowInsetsHelper.applyTopInsetPadding(binding.ticketHero);

        AppContainer container = ((DawriPosteApp) requireActivity().getApplication()).getContainer();
        viewModel = new ViewModelProvider(this, new AppViewModelFactory(container))
                .get(TicketViewModel.class);

        binding.btnGoBranches.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.customerHomeFragment));

        binding.btnCheckinQr.setOnClickListener(v -> {
            if (currentTicket == null) return;
            Bundle args = new Bundle();
            args.putString("ticketId", currentTicket.ticketId);
            args.putString("branchId", currentTicket.branchId);
            NavHostFragment.findNavController(this).navigate(R.id.action_ticket_to_scanner, args);
        });

        binding.btnExtend.setOnClickListener(v -> {
            if (currentTicket != null) {
                showExtendDialog(currentTicket);
            }
        });

        binding.btnCancel.setOnClickListener(v -> {
            if (currentTicket != null) {
                showCancelConfirm(currentTicket);
            }
        });

        binding.btnShareTicket.setOnClickListener(v -> {
            if (currentTicket != null) {
                IntentUtils.shareText(
                        requireContext(),
                        getString(R.string.my_ticket_title),
                        getString(R.string.share_ticket_fmt,
                                currentTicket.code, currentTicket.branchName,
                                currentTicket.serviceName, currentTicket.queuePosition)
                );
            }
        });

        String uid = viewModel.getAuthSource().getCurrentUid();
        if (uid != null) {
            ticketsListener = viewModel.getTicketRepository().syncActiveTickets(uid);
        }

        LiveData<List<TicketEntity>> activeLive = viewModel.observeActiveTickets();
        if (activeLive != null) {
            activeLive.observe(getViewLifecycleOwner(), tickets -> {
                if (tickets == null || tickets.isEmpty()) {
                    currentTicket = null;
                    renderEmpty();
                } else {
                    currentTicket = tickets.get(0);
                    renderTicket(currentTicket);
                    ensureQueueListener(currentTicket);
                }
            });
        }

        viewModel.observeActionResult().observe(getViewLifecycleOwner(), res -> {
            if (res == null) return;
            viewModel.clearActionResult();
            if (res.isSuccess()) {
                Toast.makeText(requireContext(), "Updated!", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(requireContext(),
                        res.errorMessage != null ? res.errorMessage : "Action failed.",
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    private void renderEmpty() {
        cancelTimer();
        stopPulse();
        heartbeatHandler.removeCallbacks(heartbeatRunnable);
        binding.cardEmpty.setVisibility(View.VISIBLE);
        binding.ticketContainer.setVisibility(View.GONE);
    }

    private void renderTicket(TicketEntity t) {
        binding.cardEmpty.setVisibility(View.GONE);
        binding.ticketContainer.setVisibility(View.VISIBLE);

        binding.tvBranchName.setText(t.branchName);
        binding.tvServiceName.setText(t.serviceName);
        binding.tvTicketCode.setText(t.code);
        binding.tvPosition.setText(getString(R.string.ticket_position_fmt, t.queuePosition));
        binding.tvPeopleAhead.setText(getString(R.string.ticket_ahead_fmt, t.peopleAhead));
        binding.tvTicketStatusBadge.setText(statusLabel(t.status));

        if (t.counterId != null && !t.counterId.isEmpty()) {
            binding.tvCounter.setVisibility(View.VISIBLE);
            binding.tvCounter.setText(getString(R.string.ticket_counter_fmt, t.counterId));
        } else {
            binding.tvCounter.setVisibility(View.GONE);
        }

        int progress = TicketViewModel.computeProgressPercent(t.peopleAheadBaseline, t.peopleAhead);
        binding.progressQueue.setProgress(progress, true);
        binding.tvProgressLabel.setText(getString(R.string.progress_label_fmt, progress));

        boolean urgent = t.status == TicketStatus.ARRIVAL_REQUIRED
                || (t.status == TicketStatus.CALLED && t.recallDeadlineAtMs > 0);
        if (urgent) {
            startPulse();
            binding.tvTicketStatusBadge.setBackgroundTintList(
                    ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.dawri_coral_container)));
            binding.tvTicketStatusBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.dawri_coral));
        } else {
            stopPulse();
            binding.tvTicketStatusBadge.setBackgroundTintList(
                    ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.dawri_indigo_container)));
            binding.tvTicketStatusBadge.setTextColor(ContextCompat.getColor(requireContext(), R.color.dawri_indigo));
        }

        boolean canCheckIn = t.status == TicketStatus.WAITING || t.status == TicketStatus.ARRIVAL_REQUIRED;
        binding.btnCheckinQr.setVisibility(canCheckIn ? View.VISIBLE : View.GONE);
        binding.btnExtend.setEnabled(!t.extensionUsed && canCheckIn);
        binding.btnExtend.setAlpha(!t.extensionUsed && canCheckIn ? 1f : 0.45f);
        binding.btnCancel.setVisibility(t.status != TicketStatus.IN_SERVICE ? View.VISIBLE : View.GONE);

        restartDualModeTimer(t);
    }

    private void restartDualModeTimer(TicketEntity t) {
        cancelTimer();
        TicketViewModel.TimerSpec spec = TicketViewModel.computeTimerSpec(t, System.currentTimeMillis());
        if (spec.mode == TicketViewModel.TimerMode.NONE) {
            binding.tvTimerLabel.setText(statusLabel(t.status));
            binding.tvCountdown.setText("--:--");
            return;
        }
        int labelRes = spec.mode == TicketViewModel.TimerMode.RECALL_DEADLINE
                ? R.string.timer_label_recall
                : (spec.mode == TicketViewModel.TimerMode.CHECKIN_DEADLINE
                ? R.string.timer_label_checkin
                : (spec.mode == TicketViewModel.TimerMode.EXTENSION_HOLD
                ? R.string.timer_label_extension
                : R.string.timer_label_wait));
        binding.tvTimerLabel.setText(labelRes);

        if (spec.remainingMs <= 0L) {
            binding.tvCountdown.setText(spec.mode == TicketViewModel.TimerMode.ESTIMATED_WAIT
                    ? R.string.timer_any_moment
                    : R.string.timer_checking_deadline);
            if (spec.mode != TicketViewModel.TimerMode.ESTIMATED_WAIT) {
                triggerImmediateTickIfAllowed(t);
            }
            return;
        }

        binding.tvCountdown.setText(TicketViewModel.formatCountdownMmSs(spec.remainingMs));
        activeTimer = new CountDownTimer(spec.remainingMs, 1000L) {
            @Override
            public void onTick(long millisUntilFinished) {
                if (binding != null) {
                    binding.tvCountdown.setText(TicketViewModel.formatCountdownMmSs(millisUntilFinished));
                }
            }

            @Override
            public void onFinish() {
                if (binding != null) {
                    binding.tvCountdown.setText(spec.mode == TicketViewModel.TimerMode.ESTIMATED_WAIT
                            ? R.string.timer_any_moment
                            : R.string.timer_checking_deadline);
                    triggerImmediateTickIfAllowed(t);
                }
            }
        }.start();
    }

    private void triggerImmediateTickIfAllowed(TicketEntity t) {
        long now = System.currentTimeMillis();
        if (now - lastFinishTickAtMs < 10_000L) {
            return;
        }
        lastFinishTickAtMs = now;
        String queueId = t.branchId + "_" + t.serviceId + "_" + t.dateKey;
        viewModel.getTicketRepository().tickQueue(queueId);
    }

    private void ensureQueueListener(TicketEntity t) {
        String queueId = t.branchId + "_" + t.serviceId + "_" + t.dateKey;
        if (queueId.equals(listeningQueueId)) {
            return;
        }
        if (queueListener != null) {
            queueListener.remove();
        }
        listeningQueueId = queueId;
        queueListener = viewModel.getTicketRepository().syncQueueForTicket(t);
    }

    private void showExtendDialog(TicketEntity t) {
        DialogExtendTicketBinding d = DialogExtendTicketBinding.inflate(getLayoutInflater());
        d.tvExtendValue.setText(getString(R.string.extend_minutes_fmt, (int) d.sliderExtendMinutes.getValue()));
        d.sliderExtendMinutes.addOnChangeListener((slider, value, fromUser) ->
                d.tvExtendValue.setText(getString(R.string.extend_minutes_fmt, Math.round(value))));
        d.chipExt5.setOnClickListener(v -> d.sliderExtendMinutes.setValue(5f));
        d.chipExt10.setOnClickListener(v -> d.sliderExtendMinutes.setValue(10f));
        d.chipExt15.setOnClickListener(v -> d.sliderExtendMinutes.setValue(15f));

        new AlertDialog.Builder(requireContext())
                .setView(d.getRoot())
                .setPositiveButton(R.string.btn_extend_ticket, (dialog, which) ->
                        viewModel.extend(t.ticketId, Math.round(d.sliderExtendMinutes.getValue())))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showCancelConfirm(TicketEntity t) {
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.cancel_confirm_title)
                .setMessage(R.string.cancel_confirm_msg)
                .setPositiveButton(R.string.btn_cancel_ticket, (dialog, which) -> viewModel.cancel(t.ticketId))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private String statusLabel(TicketStatus st) {
        switch (st) {
            case ARRIVAL_REQUIRED: return getString(R.string.ticket_status_arrival);
            case CHECKED_IN: return getString(R.string.ticket_status_checked_in);
            case CALLED: return getString(R.string.ticket_status_called);
            case IN_SERVICE: return getString(R.string.ticket_status_in_service);
            case INTERRUPTED: return getString(R.string.ticket_status_interrupted);
            default: return getString(R.string.ticket_status_waiting);
        }
    }

    private void startPulse() {
        binding.pulseRing.setVisibility(View.VISIBLE);
        if (pulseAnimator == null) {
            pulseAnimator = ObjectAnimator.ofFloat(binding.pulseRing, "alpha", 0.25f, 1f);
            pulseAnimator.setDuration(850);
            pulseAnimator.setRepeatCount(ValueAnimator.INFINITE);
            pulseAnimator.setRepeatMode(ValueAnimator.REVERSE);
            pulseAnimator.start();
        }
    }

    private void stopPulse() {
        if (pulseAnimator != null) {
            pulseAnimator.cancel();
            pulseAnimator = null;
        }
        if (binding != null) {
            binding.pulseRing.setVisibility(View.GONE);
        }
    }

    private void cancelTimer() {
        if (activeTimer != null) {
            activeTimer.cancel();
            activeTimer = null;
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
        cancelTimer();
        stopPulse();
        heartbeatHandler.removeCallbacks(heartbeatRunnable);
        if (ticketsListener != null) {
            ticketsListener.remove();
            ticketsListener = null;
        }
        if (queueListener != null) {
            queueListener.remove();
            queueListener = null;
        }
        binding = null;
        super.onDestroyView();
    }
}
