package tn.dawri.poste.ui.auth;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;

import tn.dawri.poste.R;
import tn.dawri.poste.core.UiState;
import tn.dawri.poste.core.WindowInsetsHelper;
import tn.dawri.poste.databinding.FragmentRegisterBinding;

public class RegisterFragment extends Fragment {
    private FragmentRegisterBinding binding;
    private AuthViewModel viewModel;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        binding = FragmentRegisterBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        WindowInsetsHelper.applyTopInsetPadding(binding.registerHero);

        viewModel = new ViewModelProvider(requireActivity()).get(AuthViewModel.class);
        viewModel.clearState();

        binding.btnBack.setOnClickListener(v -> NavHostFragment.findNavController(this).popBackStack());
        binding.btnGoLogin.setOnClickListener(v -> NavHostFragment.findNavController(this).popBackStack());

        binding.btnRegister.setOnClickListener(v -> {
            String name = binding.etFullName.getText() != null ? binding.etFullName.getText().toString() : "";
            String email = binding.etEmail.getText() != null ? binding.etEmail.getText().toString() : "";
            String phone = binding.etPhone.getText() != null ? binding.etPhone.getText().toString() : "";
            String pass = binding.etPassword.getText() != null ? binding.etPassword.getText().toString() : "";
            viewModel.register(name, email, phone, pass);
        });

        viewModel.observeAuthState().observe(getViewLifecycleOwner(), state -> {
            boolean loading = state.status == UiState.Status.LOADING;
            binding.progressRegister.setVisibility(loading ? View.VISIBLE : View.GONE);
            binding.btnRegister.setEnabled(!loading);

            if (state.status == UiState.Status.ERROR) {
                binding.tvError.setVisibility(View.VISIBLE);
                binding.tvError.setText(mapErrorMessage(state.message));
            } else {
                binding.tvError.setVisibility(View.GONE);
            }
        });
    }

    private String mapErrorMessage(@Nullable String raw) {
        if ("EMPTY_FIELDS".equals(raw)) {
            return getString(R.string.err_empty_fields);
        }
        if ("INVALID_EMAIL".equals(raw)) {
            return getString(R.string.err_invalid_email);
        }
        if ("SHORT_PASSWORD".equals(raw)) {
            return getString(R.string.err_short_password);
        }
        return raw != null ? raw : getString(R.string.err_empty_fields);
    }

    @Override
    public void onDestroyView() {
        binding = null;
        super.onDestroyView();
    }
}
