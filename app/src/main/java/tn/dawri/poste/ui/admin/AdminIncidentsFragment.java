package tn.dawri.poste.ui.admin;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;

import java.util.ArrayList;
import java.util.List;

import tn.dawri.poste.DawriPosteApp;
import tn.dawri.poste.R;
import tn.dawri.poste.core.AppContainer;
import tn.dawri.poste.core.DateTimeUtils;
import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.data.repository.AdminRepository;
import tn.dawri.poste.databinding.FragmentAdminListBinding;
import tn.dawri.poste.ui.common.SimpleRecordAdapter;

public class AdminIncidentsFragment extends Fragment {
    private FragmentAdminListBinding binding;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentAdminListBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        WindowInsetsHelper.applyTopInsetPadding(binding.listHero);
        binding.tvTitle.setText(R.string.admin_incidents_title);

        SimpleRecordAdapter adapter = new SimpleRecordAdapter(null);
        binding.rvItems.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvItems.setAdapter(adapter);

        AppContainer container = ((DawriPosteApp) requireActivity().getApplication()).getContainer();
        container.adminRepository().fetchIncidents(items -> {
            if (binding == null) return;
            List<SimpleRecordAdapter.Row> rows = new ArrayList<>();
            for (AdminRepository.AdminItem it : items) {
                rows.add(new SimpleRecordAdapter.Row(
                        it.id,
                        it.title,
                        it.subtitle,
                        it.badge,
                        DateTimeUtils.formatDateKey(it.atMs) + " " + DateTimeUtils.formatTimeHHmm(it.atMs)
                ));
            }
            adapter.submitList(rows);
            binding.tvEmpty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        });
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
