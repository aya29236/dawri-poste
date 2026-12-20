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
import androidx.recyclerview.widget.LinearLayoutManager;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

import tn.dawri.poste.DawriPosteApp;
import tn.dawri.poste.R;
import tn.dawri.poste.core.AppContainer;
import tn.dawri.poste.core.AppResult;
import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.databinding.FragmentAdminListBinding;
import tn.dawri.poste.ui.common.SimpleRecordAdapter;

public class AdminUsersFragment extends Fragment {
    private FragmentAdminListBinding binding;
    private SimpleRecordAdapter adapter;
    private final List<JsonObject> rawUsers = new ArrayList<>();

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
        binding.tvTitle.setText(R.string.admin_users_title);

        adapter = new SimpleRecordAdapter(row -> {
            for (JsonObject u : rawUsers) {
                if (row.id.equals(optStr(u, "uid"))) {
                    showUserActions(u);
                    break;
                }
            }
        });
        binding.rvItems.setLayoutManager(new LinearLayoutManager(requireContext()));
        binding.rvItems.setAdapter(adapter);
        loadUsers();
    }

    private void loadUsers() {
        AppContainer container = ((DawriPosteApp) requireActivity().getApplication()).getContainer();
        container.executors().io().execute(() -> {
            AppResult<JsonObject> res = container.adminRepository().fetchUsers();
            container.executors().postToMain(() -> {
                if (binding == null) return;
                rawUsers.clear();
                List<SimpleRecordAdapter.Row> rows = new ArrayList<>();
                if (res.isSuccess() && res.data != null && res.data.has("users")) {
                    JsonArray arr = res.data.getAsJsonArray("users");
                    for (JsonElement el : arr) {
                        JsonObject u = el.getAsJsonObject();
                        rawUsers.add(u);
                        String uid = optStr(u, "uid");
                        String email = optStr(u, "email");
                        String role = optStr(u, "role").toUpperCase();
                        String branch = optStr(u, "branchId");
                        boolean disabled = u.has("disabled") && u.get("disabled").getAsBoolean();
                        rows.add(new SimpleRecordAdapter.Row(
                                uid,
                                email.isEmpty() ? uid : email,
                                (branch.isEmpty() ? "" : "Branch: " + branch + " · ") + (disabled ? "DISABLED" : "ACTIVE"),
                                role,
                                uid
                        ));
                    }
                } else {
                    Toast.makeText(requireContext(),
                            res.errorMessage != null ? res.errorMessage : "Failed to load users.",
                            Toast.LENGTH_SHORT).show();
                }
                adapter.submitList(rows);
                binding.tvEmpty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
            });
        });
    }

    private void showUserActions(JsonObject u) {
        String uid = optStr(u, "uid");
        boolean disabled = u.has("disabled") && u.get("disabled").getAsBoolean();
        String toggleLabel = getString(disabled ? R.string.admin_enable_user : R.string.admin_disable_user);
        String[] opts = {toggleLabel, getString(R.string.admin_make_agent) + " (demo-tunis-centre)", "Set Customer"};

        AppContainer container = ((DawriPosteApp) requireActivity().getApplication()).getContainer();
        new AlertDialog.Builder(requireContext())
                .setTitle(optStr(u, "email"))
                .setItems(opts, (d, which) -> container.executors().io().execute(() -> {
                    AppResult<JsonObject> res;
                    if (which == 0) {
                        res = container.adminRepository().setUserDisabled(uid, !disabled, "Admin action");
                    } else if (which == 1) {
                        res = container.adminRepository().setUserRole(uid, "agent", "demo-tunis-centre");
                    } else {
                        res = container.adminRepository().setUserRole(uid, "customer", null);
                    }
                    container.executors().postToMain(() -> {
                        if (!isAdded()) return;
                        Toast.makeText(requireContext(),
                                res.isSuccess() ? "Updated & audit logged!" : (res.errorMessage != null ? res.errorMessage : "Error"),
                                Toast.LENGTH_SHORT).show();
                        if (res.isSuccess()) loadUsers();
                    });
                }))
                .show();
    }

    private static String optStr(JsonObject o, String k) {
        return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : "";
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
