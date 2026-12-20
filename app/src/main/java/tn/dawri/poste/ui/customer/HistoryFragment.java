package tn.dawri.poste.ui.customer;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.navigation.fragment.NavHostFragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.firebase.firestore.ListenerRegistration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import tn.dawri.poste.DawriPosteApp;
import tn.dawri.poste.R;
import tn.dawri.poste.core.AppContainer;
import tn.dawri.poste.core.DateTimeUtils;
import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.data.local.entity.ServiceRecordEntity;
import tn.dawri.poste.databinding.FragmentHistoryBinding;
import tn.dawri.poste.ui.common.SimpleRecordAdapter;

public class HistoryFragment extends Fragment {
    private FragmentHistoryBinding binding;
    private SimpleRecordAdapter adapter;
    private final Map<String, ServiceRecordEntity> recordsById = new HashMap<>();
    @Nullable
    private ListenerRegistration listener;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentHistoryBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        WindowInsetsHelper.applyTopInsetPadding(binding.historyHero);

        AppContainer container = ((DawriPosteApp) requireActivity().getApplication()).getContainer();
        String uid = container.authSource().getCurrentUid();

        adapter = new SimpleRecordAdapter(row -> {
            ServiceRecordEntity rec = recordsById.get(row.id);
            if (rec == null) return;
            Bundle args = new Bundle();
            args.putString("referenceCode", rec.referenceCode);
            args.putString("branchName", rec.branchName);
            args.putString("serviceName", rec.serviceName);
            args.putString("ticketCode", rec.ticketCode);
            args.putString("outcome", rec.outcome);
            args.putString("failureReason", rec.failureReason);
            args.putString("signedPayload", rec.signedPayload);
            args.putLong("endedAtMs", rec.endedAtMs);
            NavHostFragment.findNavController(this).navigate(R.id.action_history_to_record, args);
        });
        binding.rvHistory.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvHistory.setAdapter(adapter);

        binding.btnNotifications.setOnClickListener(v ->
                NavHostFragment.findNavController(this).navigate(R.id.action_history_to_notifications));

        if (uid != null) {
            listener = container.ticketRepository().syncServiceRecords(uid);
            container.ticketRepository().observeServiceRecords(uid).observe(getViewLifecycleOwner(), recs -> {
                recordsById.clear();
                List<SimpleRecordAdapter.Row> rows = new ArrayList<>();
                if (recs != null) {
                    for (ServiceRecordEntity r : recs) {
                        recordsById.put(r.recordId, r);
                        rows.add(new SimpleRecordAdapter.Row(
                                r.recordId,
                                r.ticketCode + " · " + r.branchName,
                                r.serviceName + (r.failureReason != null && !r.failureReason.isEmpty() ? " — " + r.failureReason : ""),
                                r.outcome,
                                DateTimeUtils.formatDateKey(r.endedAtMs) + " " + DateTimeUtils.formatTimeHHmm(r.endedAtMs)
                        ));
                    }
                }
                adapter.submitList(rows);
                binding.tvEmpty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
            });
        }
    }

    @Override
    public void onDestroyView() {
        if (listener != null) {
            listener.remove();
            listener = null;
        }
        binding = null;
        super.onDestroyView();
    }
}
