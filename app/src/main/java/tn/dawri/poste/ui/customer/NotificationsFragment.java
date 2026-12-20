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
import java.util.List;

import tn.dawri.poste.DawriPosteApp;
import tn.dawri.poste.core.AppContainer;
import tn.dawri.poste.core.DateTimeUtils;
import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.data.local.entity.NotificationEntity;
import tn.dawri.poste.databinding.FragmentNotificationsBinding;
import tn.dawri.poste.ui.common.SimpleRecordAdapter;

public class NotificationsFragment extends Fragment {
    private FragmentNotificationsBinding binding;
    @Nullable
    private ListenerRegistration listener;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentNotificationsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        WindowInsetsHelper.applyTopInsetPadding(binding.notifHero);

        AppContainer container = ((DawriPosteApp) requireActivity().getApplication()).getContainer();
        String uid = container.authSource().getCurrentUid();

        SimpleRecordAdapter adapter = new SimpleRecordAdapter(row -> {
            if (uid != null) {
                container.userRepository().markNotificationRead(uid, row.id);
            }
        });
        binding.rvNotifications.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvNotifications.setAdapter(adapter);
        binding.btnBack.setOnClickListener(v -> NavHostFragment.findNavController(this).popBackStack());

        if (uid != null) {
            listener = container.userRepository().syncNotifications(uid);
            container.userRepository().observeNotifications(uid).observe(getViewLifecycleOwner(), list -> {
                List<SimpleRecordAdapter.Row> rows = new ArrayList<>();
                if (list != null) {
                    for (NotificationEntity n : list) {
                        rows.add(new SimpleRecordAdapter.Row(
                                n.notificationId,
                                n.title,
                                n.body,
                                n.read ? "READ" : "NEW",
                                DateTimeUtils.formatDateKey(n.createdAtMs) + " " + DateTimeUtils.formatTimeHHmm(n.createdAtMs)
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
